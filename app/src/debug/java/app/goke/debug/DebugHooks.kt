package app.goke.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.goke.GokeApp
import app.goke.R
import app.goke.core.agenda.TimetableDiff
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.apply
import app.goke.core.model.Course
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.time.SemesterCalendar
import app.goke.core.util.Ids
import app.goke.data.DemoData
import app.goke.notify.ReminderAlertService
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FormSection
import app.goke.ui.components.NavRow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

object DebugHooks {
    internal var suppressUiForShots: Boolean = false
    private const val ACTION_MOCK_SYNC_DIFF = "app.goke.debug.ACTION_MOCK_SYNC_DIFF"
    private const val ACTION_DEBUG_ALERT = "app.goke.debug.ACTION_DEBUG_ALERT"

    fun init(ctx: Context) {
        val app = ctx.applicationContext as? GokeApp ?: return
        val filter =
            IntentFilter().apply {
                addAction(ACTION_MOCK_SYNC_DIFF)
                addAction(ACTION_DEBUG_ALERT)
            }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    when (intent?.action) {
                        ACTION_MOCK_SYNC_DIFF -> {
                            triggerMockSyncDiff(app)
                        }

                        ACTION_DEBUG_ALERT -> {
                            ReminderAlertService.start(
                                ctx = app,
                                id = 99999,
                                title = "Debug Alert",
                                text = "Press Volume Down or Pause",
                                taskId = null,
                                important = intent.getBooleanExtra("important", true),
                                courseId = null,
                            )
                        }
                    }
                }
            }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(receiver, filter)
        }
    }

    fun triggerMockSyncDiff(app: GokeApp): Boolean {
        val before =
            app.repo.snapshot.value
                .live()
        val sem = before.currentSemester ?: return false
        val cal = SemesterCalendar(sem)
        val curWeek = cal.weekOf(LocalDate.now()).coerceIn(1, sem.totalWeeks)
        val nextWeek = (curWeek + 1).coerceAtMost(sem.totalWeeks)
        val weekCourses =
            before.courses.filter {
                it.semesterId == sem.id && it.deletedAt == null && curWeek in it.weeks
            }
        val changes = mutableListOf<Change>()
        val targetModify = weekCourses.firstOrNull()
        if (targetModify != null) {
            val newRoom = if (targetModify.room.isBlank()) "Mock B-302" else "${targetModify.room} -> B-302"
            changes += Change.Modify(targetModify, targetModify.copy(room = newRoom))
        }
        val targetRemove = weekCourses.drop(1).firstOrNull()
        if (targetRemove != null) {
            changes += Change.Remove(targetRemove)
        }
        val occupiedDays = weekCourses.map { it.dayOfWeek to it.startPeriod }.toSet()
        val (addDow, addStart) =
            (1..5)
                .flatMap { d -> listOf(1, 3, 6, 8).map { p -> d to p } }
                .firstOrNull { it !in occupiedDays }
                ?: (3 to 6)
        changes +=
            Change.Add(
                Course(
                    id = "mock-diff-${Ids.next()}",
                    semesterId = sem.id,
                    name = "Mock Diff Lab",
                    teacher = "Mock",
                    room = "Lab-401",
                    dayOfWeek = addDow,
                    startPeriod = addStart,
                    endPeriod = (addStart + 1).coerceAtMost(sem.periods.size.coerceAtLeast(1)),
                    weeks = setOf(curWeek, nextWeek),
                    colorIndex = 3,
                    source = Source.IMPORT,
                ),
            )
        val nowMs = System.currentTimeMillis()
        val cs = ChangeSet(Ids.next(), "mock-sync-diff", Source.IMPORT, nowMs, changes)
        val after = before.apply(cs, nowMs).live()
        val report = TimetableDiff.fromChangeSet(before, cs)
        if (report.isEmpty) return false
        app.advanced.stageSyncDiffPreview(before, after, report)
        return true
    }

    @Composable
    fun DataScreenExtra() {
        if (!suppressUiForShots) DemoDataSection()
    }

    @Composable
    fun SettingsDebugSection() {
        if (suppressUiForShots) return
        val app = LocalApp.current
        val nav = LocalNav.current
        ExpressiveGroup(title = "Debug") {
            item {
                NavRow(
                    title = stringResource(R.string.sync_diff_title),
                    subtitle = null,
                    icon = Icons.Rounded.DateRange,
                    onClick = {
                        if (triggerMockSyncDiff(app)) {
                            nav.tab = Tab.TIMETABLE
                            nav.clearToRoot()
                        }
                    },
                )
            }
        }
    }

    @Composable
    fun JxfwDebugBanner() = Unit

    @Composable
    fun CourseSelectionDebugBanner(onRefresh: () -> Unit) = Unit
}

/** 填入一批真实含量的演示数据：整批一次提交，可在操作记录里一步撤销。 */
@Composable
private fun DemoDataSection() {
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val snap =
        app.repo.snapshot
            .collectAsState()
            .value
    val semester = snap.currentSemester
    val existing = snap.allRecords().count { it !is Semester && it.deletedAt == null }

    fun fill() {
        val sem = semester ?: return
        busy = true
        val all = snap.allRecords()
        scope.launch {
            val cs = DemoData.build(LocalDateTime.now(), sem.id, replace = true, existing = all)
            app.repo.commit(cs)
            busy = false
            actions.toast(resources.getString(R.string.demo_data_done, cs.changes.count { it is Change.Add }))
        }
    }

    FormSection(stringResource(R.string.demo_data_title)) {
        FilledTonalButton(
            enabled = !busy && semester != null,
            onClick = { if (existing > 0) confirm = true else fill() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (busy) R.string.demo_data_running else R.string.demo_data_replace))
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.demo_data_confirm_title)) },
            text = { Text(stringResource(R.string.demo_data_confirm_text, existing)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    fill()
                }) { Text(stringResource(R.string.demo_data_confirm_ok)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
