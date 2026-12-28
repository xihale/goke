package app.goke.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.agenda.CountdownEntry
import app.goke.core.agenda.CountdownSchedule
import app.goke.gokeApp
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.icons.Flag
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.SyncSystemBarsEffect
import java.time.LocalDate

/** 里程碑倒数小组件配置页：按小组件实例选择自动追踪或固定任意一条倒数日/考试。 */
class CountdownWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appWidgetId = requireAppWidgetIdOrFinish() ?: return

        val initialEventId = CountdownWidgetPrefs.getEventId(this, appWidgetId)
        val app = gokeApp

        setContent {
            val settings by app.settings.flow.collectAsStateWithLifecycle()
            val snap by app.repo.snapshot.collectAsStateWithLifecycle()
            val repoReady by app.repo.ready.collectAsStateWithLifecycle()
            SyncSystemBarsEffect(settings.darkMode)
            val schedule =
                remember(snap) {
                    CountdownSchedule.build(snap = snap, today = LocalDate.now())
                }
            GokeTheme(settings) {
                CountdownWidgetConfigScreen(
                    initialEventId = initialEventId,
                    upcoming = schedule.upcoming,
                    completed = schedule.completed,
                    isReady = repoReady,
                    onBack = { finish() },
                    onSave = { selectedEventId ->
                        saveSelection(appWidgetId, selectedEventId)
                    },
                )
            }
        }
    }

    internal fun saveSelection(
        appWidgetId: Int,
        selectedEventId: String?,
    ) {
        CountdownWidgetPrefs.setEventId(this, appWidgetId, selectedEventId)
        CountdownWidgetProvider.refreshWidgetAsync(applicationContext, appWidgetId)
        finishWithWidgetResult(appWidgetId)
    }
}

private enum class StaleSelectionReason {
    DELETED,
    COMPLETED,
}

@Composable
internal fun CountdownWidgetConfigScreen(
    initialEventId: String?,
    upcoming: List<CountdownEntry>,
    completed: List<CountdownEntry> = emptyList(),
    isReady: Boolean = true,
    onBack: () -> Unit,
    onSave: (String?) -> Unit,
) {
    val ctx = LocalContext.current
    val cleanedInitialId = initialEventId?.takeIf { it.isNotBlank() }
    val normalizedInitialId =
        cleanedInitialId?.takeIf { id -> upcoming.any { it.id == id } }
    val staleReason =
        if (!isReady || cleanedInitialId == null || normalizedInitialId != null) {
            null
        } else if (completed.any { it.id == cleanedInitialId }) {
            StaleSelectionReason.COMPLETED
        } else {
            StaleSelectionReason.DELETED
        }
    var selectedEventId by remember(normalizedInitialId) { mutableStateOf(normalizedInitialId) }

    MintScreen(
        title = stringResource(R.string.widget_countdown_config_title),
        onBack = onBack,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (staleReason != null) {
                    item(key = "stale_notice") {
                        val titleRes =
                            when (staleReason) {
                                StaleSelectionReason.COMPLETED -> R.string.widget_countdown_config_stale_completed_title
                                StaleSelectionReason.DELETED -> R.string.widget_countdown_config_stale_deleted_title
                            }
                        val descRes =
                            when (staleReason) {
                                StaleSelectionReason.COMPLETED -> R.string.widget_countdown_config_stale_completed_desc
                                StaleSelectionReason.DELETED -> R.string.widget_countdown_config_stale_deleted_desc
                            }
                        val scheme = MaterialTheme.colorScheme
                        MintCard(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .testTag("countdown_widget_stale_notice"),
                            color = scheme.tertiaryContainer,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = scheme.onTertiaryContainer,
                                    modifier = Modifier.padding(top = 1.dp).size(18.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(titleRes),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onTertiaryContainer,
                                    )
                                    Text(
                                        text = stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onTertiaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "mode_header") {
                    SectionLabel(
                        text = stringResource(R.string.widget_countdown_config_mode_label),
                        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                    )
                }
                item(key = "auto_option") {
                    ExpressiveGroupItem(index = 0, count = 1) {
                        FlatOptionRow(
                            label = stringResource(R.string.widget_countdown_config_auto_title),
                            detail = stringResource(R.string.widget_countdown_config_auto_desc),
                            selected = selectedEventId == null,
                            onClick = { selectedEventId = null },
                        )
                    }
                }
                item(key = "pick_header") {
                    SectionLabel(
                        text = stringResource(R.string.widget_countdown_config_pick_label),
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                }
                if (upcoming.isEmpty()) {
                    item(key = "empty_hint") {
                        EmptyState(
                            title = stringResource(R.string.countdowns_empty_title),
                            hint = stringResource(R.string.widget_countdown_config_empty_list),
                            icon = Icons.Rounded.Flag,
                        )
                    }
                } else {
                    itemsIndexed(upcoming, key = { _, it -> it.id }) { idx, entry ->
                        val meta = CountdownWidgetProvider.formatMeta(ctx, entry)
                        val days = CountdownWidgetProvider.countdownLabel(ctx, entry)
                        ExpressiveGroupItem(index = idx, count = upcoming.size) {
                            FlatOptionRow(
                                label = entry.title,
                                detail = "$meta · $days",
                                selected = selectedEventId == entry.id,
                                onClick = { selectedEventId = entry.id },
                            )
                        }
                    }
                }
            }
            Button(
                onClick = {
                    val effectiveSelection = selectedEventId?.takeIf { id -> upcoming.any { it.id == id } }
                    onSave(effectiveSelection)
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = stringResource(R.string.save),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
