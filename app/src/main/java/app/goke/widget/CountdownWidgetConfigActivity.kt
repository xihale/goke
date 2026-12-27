package app.goke.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.agenda.CountdownEntry
import app.goke.core.agenda.CountdownSchedule
import app.goke.data.DarkMode
import app.goke.gokeApp
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroupItem
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.components.MintScreen
import app.goke.ui.components.SectionLabel
import app.goke.ui.icons.Flag
import app.goke.ui.theme.GokeTheme
import java.time.LocalDate
import android.graphics.Color as AndroidColor

/** 里程碑倒数小组件配置页：按小组件实例选择自动追踪或固定任意一条倒数日/考试。 */
class CountdownWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appWidgetId =
            intent?.extras?.getInt(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val initialEventId = CountdownWidgetPrefs.getEventId(this, appWidgetId)
        val app = gokeApp

        setContent {
            val settings by app.settings.flow.collectAsStateWithLifecycle()
            val snap by app.repo.snapshot.collectAsStateWithLifecycle()
            val dark =
                when (settings.darkMode) {
                    DarkMode.SYSTEM -> isSystemInDarkTheme()
                    DarkMode.LIGHT -> false
                    DarkMode.DARK -> true
                }
            LaunchedEffect(dark) {
                val style =
                    if (dark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            val upcoming =
                remember(snap) {
                    CountdownSchedule.build(snap = snap, today = LocalDate.now()).upcoming
                }
            GokeTheme(settings) {
                CountdownWidgetConfigScreen(
                    initialEventId = initialEventId,
                    upcoming = upcoming,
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
        setResult(
            RESULT_OK,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
        )
        finish()
    }
}

@Composable
internal fun CountdownWidgetConfigScreen(
    initialEventId: String?,
    upcoming: List<CountdownEntry>,
    onBack: () -> Unit,
    onSave: (String?) -> Unit,
) {
    val ctx = LocalContext.current
    var selectedEventId by remember(initialEventId) { mutableStateOf(initialEventId) }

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
                onClick = { onSave(selectedEventId) },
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
