package app.goke.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.GokeApp
import app.goke.R
import app.goke.advanced.PreviewPersonSwitcher
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.importer.ParsedShiftSchedule
import app.goke.core.importer.ShiftCsvImporter
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.util.Ids
import app.goke.core.workstudy.WorkStudyLogic
import app.goke.ui.ClipboardReadResult
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.mintClickable
import app.goke.ui.liveSnapshot
import app.goke.ui.readClipboardTextSafely
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.YearMonth

/** 把 [person] 的排班暂存为课表预览（已有课程淡化、排班高亮），并回到课表。 */
internal fun stageShiftPreview(
    ctx: Context,
    app: GokeApp,
    nav: Nav,
    schedule: ParsedShiftSchedule,
    person: String,
    semester: Semester,
    fileName: String = "",
) {
    val fallbackTitle = ctx.getString(R.string.work_study_title)
    val cachedJobName =
        app.workStudy.state.value.jobName
            .trim()
    val shiftTitle =
        ShiftCsvImporter.resolveShiftTitle(
            jobName = cachedJobName,
            fileName = fileName,
            fallback = fallbackTitle,
        )
    val plan =
        ShiftCsvImporter.planForPerson(
            schedule = schedule,
            person = person,
            snapshot = app.repo.snapshot.value,
            semester = semester,
            now = System.currentTimeMillis(),
            courseTitle = shiftTitle,
            description = ctx.getString(R.string.shift_import_desc, person),
        )
    app.settings.update { it.copy(shiftPersonName = person) }
    app.advanced.stagePreview(
        changeSet = plan.changeSet,
        showOnTimetable = true,
        personSwitcher =
            PreviewPersonSwitcher(
                people = schedule.people,
                selected = person,
                onSelect = { next -> stageShiftPreview(ctx, app, nav, schedule, next, semester, fileName) },
            ),
    )
    nav.tab = Tab.TIMETABLE
    nav.clearToRoot()

    // 若岗位名尚未获取，后台触发一次刷新；拿到真实岗位名后自动更新预览或已落库的兜底排班名称
    if (cachedJobName.isEmpty() && app.workStudy.isSupported) {
        val month = YearMonth.now().toString()
        val jobId =
            app.settings.flow.value.workStudyJobId
                .trim()
        app.workStudy.refresh(month, jobId)
        app.scope.launch {
            val resolved =
                withTimeoutOrNull(20_000L) {
                    app.workStudy.state
                        .first { it.jobName.isNotBlank() }
                        .jobName
                        .trim()
                } ?: return@launch
            if (resolved == fallbackTitle) return@launch
            val curAdv = app.advanced.state.value
            val switcher = curAdv.personSwitcher
            if (curAdv.previewOnTimetable && switcher != null) {
                stageShiftPreview(ctx, app, nav, schedule, switcher.selected, semester, fileName)
            } else {
                val now = System.currentTimeMillis()
                val toRename =
                    app.repo.snapshot.value
                        .live()
                        .courses
                        .filter { c ->
                            c.semesterId == semester.id &&
                                c.isShift &&
                                (c.name == fallbackTitle || c.name == WorkStudyLogic.DEFAULT_COURSE_TITLE)
                        }
                if (toRename.isNotEmpty()) {
                    val changes = toRename.map { c -> Change.Modify(c, c.copy(name = resolved, updatedAt = now)) }
                    app.repo.commit(
                        ChangeSet(
                            id = Ids.next(),
                            description = resolved,
                            source = Source.IMPORT,
                            createdAt = now,
                            changes = changes,
                        ),
                    )
                }
            }
        }
    }
}

private fun queryDocumentDisplayName(
    ctx: Context,
    uri: Uri,
): String =
    runCatching {
        ctx.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment.orEmpty()

private fun readClipboardText(ctx: Context): String = (readClipboardTextSafely(ctx) as? ClipboardReadResult.Text)?.value.orEmpty()

/**
 * 导入排班一步到位：粘贴剪贴板或选 CSV → 认出你是谁（记忆名 / 分享名 / 仅 1 人则直接跳过）→
 * 回到课表高亮预览。多人且未匹配时只多一步「你是谁？」。
 */
@Composable
fun ShiftImportSheet(
    onDismiss: () -> Unit,
    targetSemesterId: String? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val snap = liveSnapshot()
    val sem =
        targetSemesterId?.let { id -> snap.semesters.firstOrNull { it.id == id && it.deletedAt == null } }
            ?: snap.currentSemester
    val settings = settingsState()
    val shareState by app.timetableShare.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            if (app.workStudy.isSupported) app.workStudy.hydrate()
        }
    }
    var parsed by remember { mutableStateOf<ParsedShiftSchedule?>(null) }
    var parsedFileName by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var parsing by remember { mutableStateOf(false) }
    val clipDetected = remember { ShiftCsvImporter.looksLikeShiftCsv(readClipboardText(ctx)) }

    fun acceptSchedule(
        schedule: ParsedShiftSchedule?,
        fileName: String = "",
    ) {
        if (sem == null || schedule == null) {
            failed = true
            return
        }
        failed = false
        val match = ShiftCsvImporter.matchPerson(schedule.people, settings.shiftPersonName, shareState.displayName)
        if (match != null) {
            onDismiss()
            stageShiftPreview(ctx, app, nav, schedule, match.name, sem, fileName = fileName)
        } else {
            parsedFileName = fileName
            parsed = schedule
        }
    }

    fun acceptText(text: String) {
        acceptSchedule(sem?.let { ShiftCsvImporter.parse(text, it) })
    }

    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
            if (u != null) {
                scope.launch {
                    parsing = true
                    try {
                        val (fileName, bytes) =
                            withContext(Dispatchers.IO) {
                                val name = queryDocumentDisplayName(ctx, u)
                                val data =
                                    runCatching {
                                        ctx.contentResolver.openInputStream(u)!!.use {
                                            readBytesBounded(it, MAX_IMPORT_BYTES, resources.getString(R.string.import_failed))
                                        }
                                    }.getOrNull()
                                name to data
                            }
                        val schedule =
                            if (bytes == null || sem == null) {
                                null
                            } else {
                                withContext(Dispatchers.Default) {
                                    if (ShiftCsvImporter.isZipBytes(bytes)) {
                                        ShiftCsvImporter.parseXlsx(bytes, sem)
                                    } else {
                                        ShiftCsvImporter.parse(bytes.toString(Charsets.UTF_8), sem)
                                    }
                                }
                            }
                        acceptSchedule(schedule, fileName = fileName)
                    } finally {
                        parsing = false
                    }
                }
            }
        }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val schedule = parsed
            val stage =
                when {
                    sem == null -> ShiftImportStage.NoSemester
                    schedule != null -> ShiftImportStage.PickPerson(schedule, sem)
                    else -> ShiftImportStage.Entry
                }
            MintContentSwap(
                targetState = stage,
                modifier = Modifier.fillMaxWidth(),
                animateSize = true,
                label = "shift-import-stage",
                contentKey = { it::class },
            ) { currentStage ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (currentStage) {
                        ShiftImportStage.NoSemester -> {
                            Text(stringResource(R.string.import_no_semester), style = MaterialTheme.typography.bodyMedium)
                            Button(
                                onClick = {
                                    onDismiss()
                                    nav.push(Route.EditTimetable())
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.timetable_create_semester)) }
                        }

                        is ShiftImportStage.PickPerson -> {
                            val activeSchedule = currentStage.schedule
                            val activeSem = currentStage.semester
                            Text(
                                stringResource(R.string.shift_who_are_you),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Column(
                                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                activeSchedule.people.forEach { name ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .mintClickable {
                                                onDismiss()
                                                stageShiftPreview(ctx, app, nav, activeSchedule, name, activeSem, fileName = parsedFileName)
                                            }.padding(horizontal = 4.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                        Text(
                                            stringResource(R.string.shift_count_label, activeSchedule.shiftCounts[name] ?: 0),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        ShiftImportStage.Entry -> {
                            Text(
                                stringResource(R.string.timetable_import_shift),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                stringResource(if (clipDetected) R.string.shift_clip_detected else R.string.shift_import_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            AnimatedVisibility(
                                visible = failed,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                                label = "shift-parse-failed",
                            ) {
                                Text(
                                    stringResource(R.string.shift_parse_failed),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Button(
                                enabled = !parsing,
                                onClick = { acceptText(readClipboardText(ctx)) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.shift_paste_title)) }
                            FilledTonalButton(
                                enabled = !parsing,
                                onClick = {
                                    picker.launch(
                                        arrayOf(
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "text/plain",
                                            "application/octet-stream",
                                            "*/*",
                                        ),
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.shift_pick_file)) }
                        }
                    }
                }
            }
        }
    }
}

private sealed interface ShiftImportStage {
    data object NoSemester : ShiftImportStage

    data class PickPerson(
        val schedule: ParsedShiftSchedule,
        val semester: Semester,
    ) : ShiftImportStage

    data object Entry : ShiftImportStage
}
