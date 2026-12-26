package app.goke.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.change.Edits
import app.goke.core.show.ShowInfo
import app.goke.core.show.ShowParser
import app.goke.notify.ShowTasks
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SmsCapturePermissionGroup
import app.goke.ui.components.TonalField
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val SHOW_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

@Composable
fun ShowSmsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val st by app.settings.flow.collectAsStateWithLifecycle()
    val snap by app.repo.snapshot.collectAsStateWithLifecycle()
    var sample by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ShowInfo?>(null) }
    var tried by remember { mutableStateOf(false) }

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
            SmsCapturePermissionGroup(
                title = stringResource(R.string.show_enable),
                subtitle = stringResource(R.string.show_remind_default_value),
                enabled = st.showSmsEnabled,
                onEnabledChange = { v -> app.settings.update { it.copy(showSmsEnabled = v) } },
            )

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
                                        val desc = resources.getString(R.string.show_op_desc)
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
