package app.goke.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.notify.ParcelCapture
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import android.provider.Settings as AndroidSettings

private fun listenerEnabled(ctx: Context): Boolean = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

@Composable
fun SmsCapturePermissionGroup(
    title: String,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(listenerEnabled(ctx)) }
    val hasTelephony = remember { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) }
    var smsGranted by remember { mutableStateOf(ParcelCapture.hasSmsPermissions(ctx)) }
    val redactedDetected by ParcelCapture.redactedDetected.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val askSms =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            smsGranted = ParcelCapture.hasSmsPermissions(ctx)
            if (smsGranted) {
                scope.launch { ParcelCapture.scanRecentSmsInbox(ctx) }
            }
        }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = listenerEnabled(ctx)
        smsGranted = ParcelCapture.hasSmsPermissions(ctx)
    }

    fun openListenerSettings() {
        runCatching { ctx.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun openAppDetails() {
        runCatching {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    val showSmsRow = hasTelephony
    val showRestrictedCard = !granted || (showSmsRow && !smsGranted)
    val totalCount =
        if (!enabled) {
            1
        } else {
            2 + (if (showSmsRow) 1 else 0) + (if (showRestrictedCard) 1 else 0)
        }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ExpressiveGroupItem(index = 0, count = totalCount) {
            SwitchRow(title, subtitle, enabled) { v ->
                onEnabledChange(v)
                if (v && !granted) openListenerSettings()
            }
        }
        AnimatedVisibility(
            visible = enabled,
            enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
            exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            label = "sms-capture-subrows",
        ) {
            val subCount = maxOf(totalCount, 2)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ExpressiveGroupItem(index = 1, count = subCount) {
                    ValueRow(
                        stringResource(R.string.parcel_enable_desc),
                        stringResource(if (granted) R.string.settings_perm_allowed else R.string.parcel_grant),
                        valueColor = if (granted) MintTheme.colors.success else MaterialTheme.colorScheme.primary,
                        onClick = { if (!granted) openListenerSettings() },
                    )
                }
                if (showSmsRow) {
                    ExpressiveGroupItem(index = 2, count = subCount) {
                        ValueRow(
                            stringResource(R.string.parcel_sms_perm),
                            stringResource(if (smsGranted) R.string.settings_perm_allowed else R.string.parcel_grant),
                            valueColor = if (smsGranted) MintTheme.colors.success else MaterialTheme.colorScheme.primary,
                            onClick = {
                                if (!smsGranted) {
                                    askSms.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
                                } else {
                                    openAppDetails()
                                }
                            },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = showRestrictedCard,
                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                    label = "sms-capture-restricted-card",
                ) {
                    ExpressiveGroupItem(index = subCount - 1, count = subCount) {
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)) {
                            Text(
                                stringResource(
                                    if (redactedDetected && hasTelephony && !smsGranted) {
                                        R.string.parcel_redacted_sms_hint
                                    } else {
                                        R.string.parcel_restricted_settings_hint
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { openAppDetails() }) {
                                    Text(stringResource(R.string.parcel_open_app_details))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
