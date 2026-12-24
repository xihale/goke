package app.goke.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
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
import app.goke.BuildConfig
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.show.ShowInfo
import app.goke.core.show.ShowParser
import app.goke.notify.ParcelCapture
import app.goke.notify.ShowTasks
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.ValueRow
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import android.provider.Settings as AndroidSettings

private val SHOW_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun showListenerEnabled(ctx: Context): Boolean = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

@Composable
fun ShowSmsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val st by app.settings.flow.collectAsStateWithLifecycle()
    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    var sample by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ShowInfo?>(null) }
    var tried by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(showListenerEnabled(ctx)) }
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
        granted = showListenerEnabled(ctx)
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

    MintScreen(
        title = stringResource(R.string.show_title),
        onBack = onBack,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ExpressiveGroup {
                item {
                    SwitchRow(
                        stringResource(R.string.show_enable),
                        stringResource(R.string.show_remind_default_value),
                        st.showSmsEnabled,
                    ) { v ->
                        app.settings.update { it.copy(showSmsEnabled = v) }
                        if (v && !granted) openListenerSettings()
                    }
                }
                if (st.showSmsEnabled) {
                    item {
                        ValueRow(
                            stringResource(R.string.parcel_enable_desc),
                            stringResource(if (granted) R.string.settings_perm_allowed else R.string.parcel_grant),
                            valueColor = if (granted) MintTheme.colors.success else MaterialTheme.colorScheme.primary,
                            onClick = { if (!granted) openListenerSettings() },
                        )
                    }
                    val showSmsRow = hasTelephony && !BuildConfig.STORE_BUILD
                    if (showSmsRow) {
                        item {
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
                    val showRestrictedCard = !granted || (showSmsRow && !smsGranted)
                    if (showRestrictedCard) {
                        item {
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

            ExpressiveGroup(title = stringResource(R.string.parcel_try)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TonalField(
                            stringResource(R.string.show_sample_label),
                            sample,
                            {
                                sample = it
                                tried = false
                            },
                            singleLine = false,
                            minLines = 3,
                            placeholder = stringResource(R.string.show_test_placeholder),
                        )
                        FilledTonalButton(
                            onClick = {
                                result = ShowParser.parse(sample, LocalDateTime.now())
                                tried = true
                            },
                            enabled = sample.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.parcel_recognize)) }
                        val r = result
                        if (tried && r == null) {
                            Text(stringResource(R.string.show_not_found), style = MaterialTheme.typography.bodyMedium)
                        }
                        if (r != null) {
                            MintCard {
                                Text(
                                    r.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val subtitle =
                                    listOfNotNull(
                                        r.start.format(SHOW_STAMP),
                                        r.venue.takeIf { it.isNotBlank() },
                                        r.platform.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                if (r.ticketUrl.isNotBlank()) {
                                    Text(
                                        r.ticketUrl,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                var addedForResult by remember(r) { mutableStateOf(false) }
                                Button(
                                    enabled = !addedForResult,
                                    onClick = {
                                        addedForResult = true
                                        val desc = ctx.getString(R.string.show_op_desc)
                                        actions.commit(Edits.save(snap, ShowTasks.build(ctx, r), desc, System.currentTimeMillis()), desc)
                                    },
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                ) { Text(stringResource(if (addedForResult) R.string.show_schedule_added else R.string.show_add_schedule)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
