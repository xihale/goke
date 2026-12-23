package app.goke.ui.screens

import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.BuildConfig
import app.goke.R
import app.goke.advanced.PreviewPersonSwitcher
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.change.Unify
import app.goke.core.export.ExportBundle
import app.goke.core.export.SharedTimetable
import app.goke.core.export.SharedTimetableImport
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.importer.IcsCalendar
import app.goke.core.importer.IcsImporter
import app.goke.core.importer.IcsParser
import app.goke.core.importer.ImportPlanner
import app.goke.core.importer.ImportTargetMode
import app.goke.core.importer.ParsedShiftSchedule
import app.goke.core.importer.ShiftCsvImporter
import app.goke.core.importer.WakeUpImport
import app.goke.core.importer.WakeUpImporter
import app.goke.core.importer.XlsxTimetableImporter
import app.goke.core.model.Semester
import app.goke.core.time.SemesterCalendar
import app.goke.core.util.Ids
import app.goke.debug.DebugHooks
import app.goke.share.ShareException
import app.goke.share.Sharing
import app.goke.share.TimetableShareClient
import app.goke.share.TimetableShareManager
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.ChangeList
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FieldText
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.FormSection
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintScreen
import app.goke.ui.components.NavRow
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.fullDate
import app.goke.ui.icons.Image
import app.goke.ui.icons.IosShare
import app.goke.ui.icons.Restore
import app.goke.ui.icons.UploadFile
import app.goke.ui.liveSnapshot
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

private const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
internal const val MAX_IMPORT_BYTES = 16 * 1024 * 1024

private fun readIntoBoundedBuffer(
    input: InputStream,
    maxBytes: Int,
    tooLargeMessage: String,
): ByteArrayOutputStream {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = input.read(buf)
        if (n <= 0) break
        total += n
        if (total > maxBytes) throw IllegalStateException(tooLargeMessage)
        out.write(buf, 0, n)
    }
    return out
}

internal fun readBytesBounded(
    input: InputStream,
    maxBytes: Int,
    tooLargeMessage: String,
): ByteArray = readIntoBoundedBuffer(input, maxBytes, tooLargeMessage).toByteArray()

private fun readUtf8Bounded(
    input: InputStream,
    maxBytes: Int,
    tooLargeMessage: String,
): String = readIntoBoundedBuffer(input, maxBytes, tooLargeMessage).toString(Charsets.UTF_8.name())

@Composable
fun DataScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val st = settingsState()
    var restoreBundle by remember { mutableStateOf<ExportBundle?>(null) }
    var busy by remember { mutableStateOf(false) }

    val pickBackup =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    val parsed =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val text =
                                    ctx.contentResolver.openInputStream(uri)!!.use { input ->
                                        readUtf8Bounded(input, MAX_BACKUP_BYTES, ctx.getString(R.string.restore_failed))
                                    }
                                ExportBundle.fromJson(text)
                            }
                        }
                    parsed.onSuccess { restoreBundle = it }.onFailure { actions.toast(ctx.getString(R.string.restore_failed)) }
                }
            }
        }

    MintScreen(title = stringResource(R.string.data_title), onBack = onBack) {
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "import") {
                ExpressiveGroup(title = stringResource(R.string.section_import)) {
                    item {
                        NavRow(stringResource(R.string.import_file), null, Icons.Rounded.UploadFile) { nav.push(Route.Import(null)) }
                    }
                    if (!BuildConfig.STORE_BUILD) {
                        item {
                            NavRow(stringResource(R.string.share_import_title), null, Icons.Rounded.Share) { nav.push(Route.ShareImport()) }
                        }
                    }
                }
            }
            item(key = "backup") {
                ExpressiveGroup(title = stringResource(R.string.section_backup)) {
                    item {
                        Column(Modifier.fillMaxWidth()) {
                            SwitchRow(stringResource(R.string.auto_backup), stringResource(R.string.auto_backup_desc, st.backupKeep), st.autoBackup) { v ->
                                app.settings.update { it.copy(autoBackup = v) }
                            }
                            AnimatedVisibility(
                                visible = st.autoBackup,
                                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.spec()),
                                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.spec()),
                            ) {
                                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                    Text(stringResource(R.string.backup_keep), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                                    MinutesChoiceRow(listOf(7, 14, 30), st.backupKeep, 1..365, dialogTitle = stringResource(R.string.backup_keep), label = { stringResource(R.string.backup_keep_n, it) }) { v ->
                                        app.settings.update { it.copy(backupKeep = v) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "export") {
                ExpressiveGroup(title = stringResource(R.string.section_export)) {
                    // 商店渠道禁用在线课表分享入口
                    if (!BuildConfig.STORE_BUILD) {
                        item {
                            NavRow(
                                stringResource(R.string.timetable_export_quick_share),
                                null,
                                Icons.Rounded.IosShare,
                                trailing = stringResource(R.string.share_experimental_tag),
                                enabled = !busy,
                            ) {
                                nav.push(Route.TimetableShare)
                            }
                        }
                    }
                    item {
                        NavRow(
                            stringResource(R.string.timetable_export_xlsx),
                            null,
                            Icons.Rounded.IosShare,
                            enabled = !busy,
                        ) {
                            scope.launch {
                                busy = true
                                try {
                                    val curSnap = app.repo.snapshot.value
                                    val shareName =
                                        app.timetableShare.state.value.displayName
                                            .takeIf { it.isNotBlank() }
                                    val f =
                                        withContext(Dispatchers.IO) {
                                            Sharing.exportTimetableXlsx(ctx, curSnap, showTeacher = st.showTeacher, displayName = shareName)
                                        }
                                    Sharing.share(ctx, f, Sharing.MIME_XLSX)
                                } catch (_: Throwable) {
                                    actions.toast(ctx.getString(R.string.export_failed))
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                    item {
                        NavRow(stringResource(R.string.export_ics), null, Icons.Rounded.IosShare, enabled = !busy) {
                            scope.launch {
                                busy = true
                                try {
                                    val curSnap = app.repo.snapshot.value
                                    val f = withContext(Dispatchers.IO) { Sharing.exportIcs(ctx, curSnap) }
                                    Sharing.share(ctx, f, "text/calendar")
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                    item {
                        NavRow(stringResource(R.string.export_image), null, Icons.Rounded.Image, enabled = !busy) {
                            scope.launch {
                                busy = true
                                try {
                                    val curSnap = app.repo.snapshot.value
                                    val sem = curSnap.currentSemester
                                    val week = sem?.let { SemesterCalendar(it).currentWeek(LocalDate.now()) } ?: 1
                                    val f = withContext(Dispatchers.Default) { Sharing.exportTimetableImage(ctx, curSnap, st, week) }
                                    if (f != null) Sharing.share(ctx, f, "image/png") else actions.toast(ctx.getString(R.string.export_failed))
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                    item {
                        NavRow(stringResource(R.string.export_json), null, Icons.Rounded.IosShare, enabled = !busy) {
                            scope.launch {
                                busy = true
                                try {
                                    val f = withContext(Dispatchers.IO) { Sharing.exportJson(ctx, app.repo.snapshot.value) }
                                    Sharing.share(ctx, f, "application/json")
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }
            }
            item(key = "restore") {
                ExpressiveGroup(title = stringResource(R.string.section_restore)) {
                    item {
                        NavRow(stringResource(R.string.restore_json), null, Icons.Rounded.Restore, enabled = !busy) {
                            pickBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                        }
                    }
                }
            }
            item(key = "demo_data") {
                DebugHooks.DataScreenExtra()
            }
        }
    }
    restoreBundle?.let { b ->
        ConfirmDialog(
            stringResource(R.string.restore_json),
            stringResource(R.string.restore_confirm, b.snapshot.courses.size, b.snapshot.events.size, b.snapshot.tasks.size),
            stringResource(R.string.restore_action),
            {
                scope.launch {
                    app.repo.replaceAll(b.snapshot)
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(ctx.getString(R.string.restored_toast))
                }
            },
            { restoreBundle = null },
            danger = true,
        )
    }
}

private enum class IcsMode { COURSES, EVENTS }

private sealed interface ImportState {
    data object Pick : ImportState

    data object Loading : ImportState

    data class Failed(
        val message: String,
    ) : ImportState

    data class Ready(
        val kind: Kind,
        val bytes: ByteArray?,
        val text: String?,
    ) : ImportState

    enum class Kind { XLSX, WAKEUP, ICS, SHIFT_CSV, SHIFT_XLSX }
}

private fun readName(
    ctx: Context,
    uri: Uri,
): String =
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

@Composable
fun ImportScreen(
    uri: String?,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val snap = liveSnapshot()
    val settings = settingsState()
    val shareState by app.timetableShare.state.collectAsStateWithLifecycle()
    val sem = snap.currentSemester
    val activeSemesters =
        remember(snap.semesters) {
            snap.semesters
                .filter { it.deletedAt == null }
                .sortedWith(compareByDescending<Semester> { it.isCurrent }.thenBy { it.isReference }.thenByDescending { it.week1Monday })
        }
    var state by remember { mutableStateOf<ImportState>(if (uri == null) ImportState.Pick else ImportState.Loading) }
    var fileName by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(IcsMode.COURSES) }
    var useSuggestedWeek1 by remember { mutableStateOf(false) }
    var targetMode by remember { mutableStateOf(ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = false)) }
    var selectedSemesterId by remember { mutableStateOf<String?>(sem?.id ?: activeSemesters.firstOrNull()?.id) }
    var replaceImported by remember { mutableStateOf(false) }
    var referenceName by remember { mutableStateOf("") }
    LaunchedEffect(activeSemesters) {
        if (activeSemesters.isEmpty()) {
            if (targetMode == ImportTargetMode.EXISTING_SEMESTER) {
                targetMode = ImportTargetMode.AUTO_PRIMARY
            }
            selectedSemesterId = null
        } else {
            if (targetMode == ImportTargetMode.AUTO_PRIMARY) {
                targetMode = ImportTargetMode.EXISTING_SEMESTER
            }
            if (selectedSemesterId == null || activeSemesters.none { it.id == selectedSemesterId }) {
                selectedSemesterId = sem?.id ?: activeSemesters.first().id
            }
        }
    }

    fun load(u: Uri) {
        state = ImportState.Loading
        scope.launch {
            val res =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val name = readName(ctx, u)
                        val tooLargeMsg = ctx.getString(R.string.import_failed)
                        name to
                            ctx.contentResolver.openInputStream(u)!!.use { raw ->
                                val input = BufferedInputStream(raw)
                                input.mark(4)
                                val header = ByteArray(4)
                                var headerLen = 0
                                while (headerLen < header.size) {
                                    val n = input.read(header, headerLen, header.size - headerLen)
                                    if (n <= 0) break
                                    headerLen += n
                                }
                                input.reset()
                                val isZip = headerLen == 4 && ShiftCsvImporter.isZipBytes(header)
                                if (isZip) {
                                    val bytes = readBytesBounded(input, MAX_IMPORT_BYTES, tooLargeMsg)
                                    val kind =
                                        if (ShiftCsvImporter.looksLikeShiftXlsx(bytes)) {
                                            ImportState.Kind.SHIFT_XLSX
                                        } else {
                                            ImportState.Kind.XLSX
                                        }
                                    ImportState.Ready(kind, bytes, null)
                                } else {
                                    val text = readUtf8Bounded(input, MAX_IMPORT_BYTES, tooLargeMsg)
                                    val kind =
                                        when {
                                            ShiftCsvImporter.looksLikeShiftCsv(text) -> ImportState.Kind.SHIFT_CSV
                                            WakeUpImporter.looksLikeWakeUp(text) || name.endsWith(".wakeup_schedule", ignoreCase = true) -> ImportState.Kind.WAKEUP
                                            else -> ImportState.Kind.ICS
                                        }
                                    ImportState.Ready(kind, null, text)
                                }
                            }
                    }
                }
            res
                .onSuccess { (name, s) ->
                    fileName = name
                    state = s
                }.onFailure { state = ImportState.Failed(it.message.orEmpty()) }
        }
    }
    LaunchedEffect(uri) { if (uri != null) load(Uri.parse(uri)) }
    val pickerMimes = arrayOf("text/calendar", "text/csv", "text/comma-separated-values", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream", "*/*")
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) load(u) }
    // 从课表「课表文件」进来时直接弹出系统选择器，不再先看一页空状态
    LaunchedEffect(Unit) { if (uri == null) picker.launch(pickerMimes) }

    MintScreen(title = stringResource(R.string.import_file), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val s = state) {
                ImportState.Pick -> {
                    EmptyState(
                        title = stringResource(R.string.import_file),
                        hint = stringResource(R.string.import_pick_hint),
                        icon = Icons.Rounded.UploadFile,
                        actionLabel = stringResource(R.string.import_pick),
                        onAction = {
                            picker.launch(pickerMimes)
                        },
                    )
                }

                ImportState.Loading -> {
                    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
                }

                is ImportState.Failed -> {
                    Text(stringResource(R.string.import_failed), style = MaterialTheme.typography.titleMedium)
                    Text(s.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilledTonalButton(onClick = { state = ImportState.Pick }) { Text(stringResource(R.string.import_pick_again)) }
                }

                is ImportState.Ready -> {
                    if (s.kind == ImportState.Kind.SHIFT_CSV || s.kind == ImportState.Kind.SHIFT_XLSX) {
                        if (sem == null) {
                            EmptyState(
                                stringResource(R.string.import_no_semester),
                                icon = Icons.Rounded.UploadFile,
                                actionLabel = stringResource(R.string.timetable_create_semester),
                                onAction = { nav.push(Route.EditTimetable) },
                            )
                            return@Column
                        }
                        var parsed by remember(s, sem) { mutableStateOf<ParsedShiftSchedule?>(null) }
                        var parseDone by remember(s, sem) { mutableStateOf(false) }
                        LaunchedEffect(s, sem) {
                            parseDone = false
                            parsed =
                                withContext(Dispatchers.Default) {
                                    if (s.kind == ImportState.Kind.SHIFT_XLSX) {
                                        ShiftCsvImporter.parseXlsx(s.bytes ?: return@withContext null, sem)
                                    } else {
                                        ShiftCsvImporter.parse(s.text.orEmpty(), sem)
                                    }
                                }
                            parseDone = true
                        }
                        if (!parseDone) {
                            Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                                CircularProgressIndicator()
                            }
                            return@Column
                        }
                        val schedule = parsed
                        if (schedule == null) {
                            MintCard(color = MaterialTheme.colorScheme.errorContainer) {
                                Text(
                                    stringResource(R.string.shift_parse_failed),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            val initialMatch =
                                remember(schedule, settings.shiftPersonName, shareState.displayName) {
                                    ShiftCsvImporter.matchPerson(schedule.people, settings.shiftPersonName, shareState.displayName)
                                }

                            fun stageForPerson(person: String) = stageShiftPreview(ctx, app, nav, schedule, person, sem, fileName = fileName)

                            // 已有记忆姓名 / 课表分享名匹配 / 仅 1 人时，直接进课表高亮预览（顶栏仍可一键切换人员）
                            LaunchedEffect(schedule, initialMatch) {
                                if (initialMatch != null) {
                                    stageForPerson(initialMatch.name)
                                }
                            }

                            if (initialMatch == null) {
                                MintCard {
                                    Text(fileName.ifBlank { stringResource(R.string.import_file) }, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(
                                            if (s.kind == ImportState.Kind.SHIFT_XLSX) {
                                                R.string.import_kind_shift_xlsx
                                            } else {
                                                R.string.import_kind_shift_csv
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                FormSection(stringResource(R.string.shift_who_are_you)) {
                                    FlatOptionGroup<String?>(
                                        options =
                                            schedule.people.map { name ->
                                                name to stringResource(R.string.shift_person_chip, name, schedule.shiftCounts[name] ?: 0)
                                            },
                                        selected = null,
                                        onSelect = { it?.let(::stageForPerson) },
                                    )
                                }
                            }
                        }
                        FilledTonalButton(
                            onClick = { state = ImportState.Pick },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.import_pick_again)) }
                        return@Column
                    }
                    var committed by remember(s) { mutableStateOf(false) }
                    val now = remember(s) { System.currentTimeMillis() }
                    var wakeUpParsed by remember(s) { mutableStateOf<WakeUpImport?>(null) }
                    var applyWakeUpMeta by remember(s) { mutableStateOf(false) }
                    val newSemId = remember(s) { Ids.next() }
                    val defaultRefName =
                        remember(fileName) {
                            fileName.substringBeforeLast('.').ifBlank { ctx.getString(R.string.timetable_badge_reference) }
                        }
                    LaunchedEffect(fileName) {
                        if (referenceName.isBlank()) referenceName = defaultRefName
                    }
                    val cal: IcsCalendar? =
                        remember(s) {
                            if (s.kind == ImportState.Kind.ICS) IcsParser.parse(s.text.orEmpty()).value else null
                        }
                    val suggested: LocalDate? =
                        remember(cal, wakeUpParsed) {
                            if (s.kind == ImportState.Kind.WAKEUP) {
                                wakeUpParsed?.suggestedWeek1Monday
                            } else {
                                cal?.let { IcsImporter.suggestWeek1Monday(it) }
                            }
                        }
                    LaunchedEffect(cal) {
                        if (cal != null) mode = if (IcsImporter.looksLikeTimetable(cal)) IcsMode.COURSES else IcsMode.EVENTS
                    }
                    val isTimetableImport = s.kind == ImportState.Kind.XLSX || s.kind == ImportState.Kind.WAKEUP || mode == IcsMode.COURSES
                    val defaultSemName = stringResource(R.string.semester_create_default_name)
                    val todayMonday = remember { LocalDate.now().with(DayOfWeek.MONDAY) }
                    val selectedExistingSem: Semester? =
                        activeSemesters.firstOrNull { it.id == selectedSemesterId } ?: sem ?: activeSemesters.firstOrNull()
                    val effectiveMode: ImportTargetMode =
                        if (activeSemesters.isEmpty() && targetMode == ImportTargetMode.EXISTING_SEMESTER) {
                            ImportTargetMode.AUTO_PRIMARY
                        } else {
                            targetMode
                        }
                    val effectiveRefName = referenceName.trim().ifBlank { defaultRefName }
                    val wuMeta = if (s.kind == ImportState.Kind.WAKEUP) wakeUpParsed else null
                    val applyMetaForResolve =
                        when {
                            s.kind == ImportState.Kind.WAKEUP -> applyWakeUpMeta
                            s.kind == ImportState.Kind.ICS -> useSuggestedWeek1
                            else -> false
                        }
                    val usedSem: Semester =
                        ImportPlanner.resolveTargetSemester(
                            mode = effectiveMode,
                            existingSemester = selectedExistingSem,
                            baseFallbackSemester = sem ?: selectedExistingSem,
                            newSemesterId = newSemId,
                            referenceName = effectiveRefName,
                            autoPrimaryName = defaultSemName,
                            fallbackWeek1Monday = todayMonday,
                            now = now,
                            applyMetadata = applyMetaForResolve,
                            suggestedWeek1Monday = suggested,
                            suggestedTotalWeeks = wuMeta?.suggestedTotalWeeks,
                            suggestedPeriods = wuMeta?.suggestedPeriods.orEmpty(),
                        )
                    val effectiveReplaceImported = effectiveMode == ImportTargetMode.EXISTING_SEMESTER && replaceImported
                    val desc = ctx.getString(R.string.import_op_desc, fileName)
                    // 计算变更集（预览与最终应用用同一个）；XLSX/WakeUp/ICS 解析放在后台，避免大文件卡主线程
                    var plan by remember { mutableStateOf<PlanResult?>(null) }
                    LaunchedEffect(s, mode, usedSem, snap, desc, effectiveReplaceImported) {
                        plan =
                            withContext(Dispatchers.Default) {
                                runCatching {
                                    when {
                                        s.kind == ImportState.Kind.XLSX -> {
                                            val r = XlsxTimetableImporter.import(s.bytes ?: ByteArray(0), usedSem, now)
                                            PlanResult(
                                                r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                r.warnings,
                                                r.errors,
                                                r.value?.skipped.orEmpty(),
                                                r.value?.maxWeek ?: 0,
                                            )
                                        }

                                        s.kind == ImportState.Kind.WAKEUP -> {
                                            val r = WakeUpImporter.import(s.text.orEmpty(), usedSem, now)
                                            wakeUpParsed = r.value
                                            val mappedErrors =
                                                if (r.errors.isNotEmpty()) {
                                                    listOf(ctx.getString(R.string.import_parse_wakeup_failed))
                                                } else {
                                                    emptyList()
                                                }
                                            PlanResult(
                                                r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                r.warnings,
                                                mappedErrors,
                                                r.value?.skipped.orEmpty(),
                                                r.value?.maxWeek ?: 0,
                                            )
                                        }

                                        cal == null -> {
                                            PlanResult(null, emptyList(), listOf(ctx.getString(R.string.import_parse_ics_failed)), emptyList(), 0)
                                        }

                                        mode == IcsMode.COURSES -> {
                                            val r = IcsImporter.toCourses(cal, usedSem, now)
                                            PlanResult(
                                                r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                r.warnings,
                                                r.errors,
                                                r.value?.skipped.orEmpty(),
                                                r.value?.maxWeek ?: 0,
                                            )
                                        }

                                        else -> {
                                            val ev = IcsImporter.toEvents(cal, now)
                                            val tk = IcsImporter.toTasks(cal, now)
                                            // 日程并进待办：导入的日历事件也落成待办
                                            val recs = ev.value.orEmpty().map { Unify.eventToTask(it, it.id, 0) } + tk.value.orEmpty()
                                            PlanResult(ImportPlanner.planAdds(recs, now, desc), ev.warnings + tk.warnings, ev.errors + tk.errors, emptyList(), 0)
                                        }
                                    }
                                }.getOrElse { PlanResult(null, emptyList(), listOf(it.message.orEmpty()), emptyList(), 0) }
                            }
                    }
                    val effectiveSem: Semester =
                        if (effectiveMode == ImportTargetMode.AUTO_PRIMARY || effectiveMode == ImportTargetMode.NEW_REFERENCE) {
                            usedSem.copy(totalWeeks = maxOf(usedSem.totalWeeks, plan?.maxWeek ?: 0))
                        } else {
                            usedSem
                        }
                    val finalCs: ChangeSet? =
                        plan?.cs?.let { cs ->
                            if (!isTimetableImport) {
                                cs
                            } else {
                                ImportPlanner.finalizeTimetableChangeSet(
                                    cs = cs,
                                    mode = effectiveMode,
                                    existingSemester = selectedExistingSem,
                                    usedSemester = usedSem,
                                    maxWeek = plan?.maxWeek ?: 0,
                                )
                            }
                        }

                    MintCard {
                        Text(fileName.ifBlank { stringResource(R.string.import_file) }, style = MaterialTheme.typography.titleMedium)
                        val kindRes =
                            when (s.kind) {
                                ImportState.Kind.XLSX -> R.string.import_kind_xlsx
                                ImportState.Kind.WAKEUP -> R.string.import_kind_wakeup
                                else -> R.string.import_kind_ics
                            }
                        Text(stringResource(kindRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val wu = wakeUpParsed
                        if (s.kind == ImportState.Kind.WAKEUP && wu != null) {
                            Text(
                                stringResource(R.string.import_wakeup_summary, wu.courses.size, wu.maxWeek),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (s.kind == ImportState.Kind.WAKEUP && effectiveMode != ImportTargetMode.AUTO_PRIMARY) {
                        val wu = wakeUpParsed
                        val compareSem = if (effectiveMode == ImportTargetMode.EXISTING_SEMESTER) selectedExistingSem else sem
                        val hasMeta =
                            wu != null &&
                                (
                                    (wu.suggestedWeek1Monday != null && wu.suggestedWeek1Monday != compareSem?.week1Monday) ||
                                        (wu.suggestedTotalWeeks != null && wu.suggestedTotalWeeks != compareSem?.totalWeeks) ||
                                        wu.suggestedPeriods.isNotEmpty()
                                )
                        if (hasMeta && wu != null) {
                            val parts =
                                buildList {
                                    wu.suggestedWeek1Monday?.let { add(ctx.getString(R.string.import_meta_week1, ctx.fullDate(it))) }
                                    wu.suggestedTotalWeeks?.let { add(ctx.getString(R.string.import_meta_weeks, it)) }
                                    if (wu.suggestedPeriods.isNotEmpty()) add(ctx.getString(R.string.import_meta_periods, wu.suggestedPeriods.size))
                                }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.import_wakeup_apply_meta), style = MaterialTheme.typography.bodyMedium)
                                    if (parts.isNotEmpty()) {
                                        Text(
                                            stringResource(R.string.import_wakeup_meta_detail, parts.joinToString(" · ")),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(applyWakeUpMeta, { applyWakeUpMeta = it })
                            }
                        }
                    }
                    if (s.kind == ImportState.Kind.ICS && cal != null) {
                        SegmentedPill(
                            listOf(IcsMode.COURSES to stringResource(R.string.import_as_courses), IcsMode.EVENTS to stringResource(R.string.import_as_events)),
                            mode,
                            { mode = it },
                        )
                    }
                    if (isTimetableImport) {
                        ImportDestinationSection(
                            activeSemesters = activeSemesters,
                            mode = effectiveMode,
                            onModeChange = { targetMode = it },
                            selectedSemesterId = selectedExistingSem?.id,
                            onSelectedSemesterIdChange = { selectedSemesterId = it },
                            referenceName = referenceName,
                            onReferenceNameChange = { referenceName = it },
                            replaceImported = replaceImported,
                            onReplaceImportedChange = { replaceImported = it },
                            autoPrimaryName = effectiveSem.name,
                            autoPrimaryWeek1 = effectiveSem.week1Monday,
                        )
                    }
                    if (effectiveMode == ImportTargetMode.EXISTING_SEMESTER && selectedExistingSem != null && suggested != null && suggested != selectedExistingSem.week1Monday && isTimetableImport) {
                        if (s.kind == ImportState.Kind.ICS) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.import_use_week1, ctx.fullDate(suggested)), style = MaterialTheme.typography.bodyMedium)
                                    Text(stringResource(R.string.import_current_week1, ctx.fullDate(selectedExistingSem.week1Monday)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(useSuggestedWeek1, { useSuggestedWeek1 = it })
                            }
                        }
                    }
                    val p = plan
                    if (p == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        if (p.errors.isNotEmpty()) {
                            MintCard(color = MaterialTheme.colorScheme.errorContainer) {
                                p.errors.forEach { Text(it, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                        if (p.maxWeek > effectiveSem.totalWeeks) Text(stringResource(R.string.import_weeks_exceed, p.maxWeek, effectiveSem.totalWeeks), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        if (p.skipped.isNotEmpty()) Text(stringResource(R.string.import_skipped, p.skipped.size, p.skipped.take(3).joinToString("、")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        p.warnings.take(5).forEach { Text("· $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

                        val cs = finalCs
                        val isRefDestination = effectiveMode == ImportTargetMode.NEW_REFERENCE
                        if (cs != null) {
                            if (cs.isEmpty) {
                                Text(stringResource(R.string.import_nothing_new), style = MaterialTheme.typography.bodyMedium)
                            } else if (isTimetableImport && !isRefDestination) {
                                Text(
                                    stringResource(R.string.changes_breakdown, cs.addCount, cs.modifyCount, cs.removeCount),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = {
                                        app.advanced.stagePreview(cs, showOnTimetable = true)
                                        nav.tab = Tab.TIMETABLE
                                        nav.clearToRoot()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.shift_preview_on_timetable)) }
                            } else {
                                Text(stringResource(R.string.changes_breakdown, cs.addCount, cs.modifyCount, cs.removeCount), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                ChangeList(cs, snap)
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    enabled = !committed,
                                    onClick = {
                                        if (committed) return@Button
                                        committed = true
                                        actions.feedback(FeedbackEvent.SUCCESS)
                                        actions.commit(cs, ctx.getString(R.string.imported_toast))
                                        nav.tab = Tab.TIMETABLE
                                        nav.clearToRoot()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(if (isRefDestination && isTimetableImport) R.string.import_reference_apply else R.string.apply_changes)) }
                            }
                        }
                    }
                    FilledTonalButton(
                        enabled = !committed,
                        onClick = {
                            state = ImportState.Pick
                            useSuggestedWeek1 = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.import_pick_again)) }
                }
            }
        }
    }
}

private data class PlanResult(
    val cs: ChangeSet?,
    val warnings: List<String>,
    val errors: List<String>,
    val skipped: List<String>,
    val maxWeek: Int,
)

/** 从同学分享的工课链接、分享码或 `goke://share` 深链拉取课表，预览后按标准 ChangeSet 导入。 */
@Composable
fun ImportShareScreen(
    initialInput: String?,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val snap = liveSnapshot()
    val shareState by app.timetableShare.state.collectAsStateWithLifecycle()
    val sem = snap.currentSemester
    val activeSemesters =
        remember(snap.semesters) {
            snap.semesters
                .filter { it.deletedAt == null }
                .sortedWith(compareByDescending<Semester> { it.isCurrent }.thenBy { it.isReference }.thenByDescending { it.week1Monday })
        }

    var input by remember { mutableStateOf(initialInput.orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var fetchedPayload by remember { mutableStateOf<SharedTimetablePayload?>(null) }
    var parsedImport by remember { mutableStateOf<SharedTimetableImport?>(null) }
    var warnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var applySemesterMeta by remember { mutableStateOf(false) }
    var targetMode by remember { mutableStateOf(ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = true)) }
    var selectedSemesterId by remember { mutableStateOf<String?>(sem?.id ?: activeSemesters.firstOrNull()?.id) }
    var replaceImported by remember { mutableStateOf(false) }
    var referenceName by remember { mutableStateOf("") }
    var newSemId by remember { mutableStateOf(Ids.next()) }
    val todayMonday = remember { LocalDate.now().with(DayOfWeek.MONDAY) }

    LaunchedEffect(activeSemesters) {
        if (activeSemesters.isEmpty()) {
            if (targetMode == ImportTargetMode.EXISTING_SEMESTER) {
                targetMode = ImportTargetMode.AUTO_PRIMARY
            }
            selectedSemesterId = null
        } else {
            if (targetMode == ImportTargetMode.AUTO_PRIMARY) {
                targetMode = ImportTargetMode.NEW_REFERENCE
            }
            if (selectedSemesterId == null || activeSemesters.none { it.id == selectedSemesterId }) {
                selectedSemesterId = sem?.id ?: activeSemesters.first().id
            }
        }
    }

    fun fetch(raw: String) {
        if (loading) return
        val parsedRef = TimetableShareClient.parseShareInput(raw)
        if (parsedRef == null) {
            errorMsg = ctx.getString(R.string.share_import_invalid_input)
            return
        }
        val targetServer =
            TimetableShareClient.resolveAllowedServer(
                parsedServerUrl = parsedRef.serverUrl,
                configuredServerUrl = shareState.serverUrl,
                defaultServerUrl = shareState.defaultServerUrl.ifBlank { TimetableShareManager.DEFAULT_SERVER_URL },
            )
        if (targetServer == null) {
            errorMsg = ctx.getString(R.string.share_import_untrusted_server)
            return
        }
        loading = true
        errorMsg = null
        fetchedPayload = null
        parsedImport = null
        warnings = emptyList()
        val parseBaseSem =
            sem ?: ImportPlanner.defaultSemester(
                name = ctx.getString(R.string.semester_create_default_name),
                week1Monday = todayMonday,
                now = System.currentTimeMillis(),
            )
        scope.launch {
            try {
                val payload = TimetableShareClient(targetServer).getShare(parsedRef.code)
                val now = System.currentTimeMillis()
                val res = withContext(Dispatchers.Default) { SharedTimetable.toImport(payload, parseBaseSem, now) }
                val value = res.value
                if (!res.ok || value == null) {
                    errorMsg = ctx.getString(R.string.import_failed)
                } else if (value.courses.isEmpty()) {
                    errorMsg = ctx.getString(R.string.share_import_empty_courses)
                } else {
                    fetchedPayload = payload
                    parsedImport = value
                    warnings = res.warnings
                    newSemId = Ids.next()
                    targetMode = ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = true)
                    referenceName =
                        value.displayName.ifBlank {
                            value.semesterName.ifBlank { ctx.getString(R.string.share_import_default_name) }
                        }
                }
            } catch (e: ShareException) {
                errorMsg =
                    if (e.status == 404 || e.status == 410) {
                        ctx.getString(R.string.share_import_expired_or_not_found)
                    } else {
                        e.message ?: ctx.getString(R.string.import_failed)
                    }
            } catch (e: Throwable) {
                errorMsg = e.message ?: ctx.getString(R.string.import_failed)
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(initialInput) {
        if (!initialInput.isNullOrBlank() && fetchedPayload == null && !loading) {
            fetch(initialInput)
        }
    }

    MintScreen(title = stringResource(R.string.share_import_title), onBack = onBack) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MintCard {
                Text(stringResource(R.string.share_import_hint), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                TonalField(
                    label = "",
                    value = input,
                    onChange = { input = it },
                    placeholder = stringResource(R.string.share_import_placeholder),
                    singleLine = true,
                    imeAction = ImeAction.Done,
                    onImeAction = { if (!loading && input.isNotBlank()) fetch(input) },
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val cm = ctx.getSystemService(ClipboardManager::class.java)
                            val clip =
                                cm
                                    ?.primaryClip
                                    ?.getItemAt(0)
                                    ?.coerceToText(ctx)
                                    ?.toString()
                                    .orEmpty()
                                    .trim()
                            if (clip.isNotEmpty()) {
                                input = clip
                            }
                        },
                        enabled = !loading,
                    ) { Text(stringResource(R.string.share_import_paste)) }
                    Button(
                        onClick = { fetch(input) },
                        enabled = !loading && input.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(if (loading) R.string.share_import_fetching else R.string.share_import_fetch))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.share_import_server_hint, shareState.effectiveServerUrl.ifBlank { TimetableShareManager.DEFAULT_SERVER_URL }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            errorMsg?.let { msg ->
                MintCard(color = MaterialTheme.colorScheme.errorContainer) {
                    Text(msg, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }

            val imported = parsedImport
            if (imported != null) {
                val now = remember(imported) { System.currentTimeMillis() }
                val label = imported.displayName.ifBlank { imported.semesterName.ifBlank { ctx.getString(R.string.share_import_default_name) } }
                val autoPrimaryName = imported.semesterName.ifBlank { ctx.getString(R.string.semester_create_default_name) }
                val effectiveRefName = referenceName.trim().ifBlank { label }
                val selectedExistingSem =
                    activeSemesters.firstOrNull { it.id == selectedSemesterId } ?: sem ?: activeSemesters.firstOrNull()
                val effectiveMode =
                    if (activeSemesters.isEmpty() && targetMode == ImportTargetMode.EXISTING_SEMESTER) {
                        ImportTargetMode.AUTO_PRIMARY
                    } else {
                        targetMode
                    }
                val desc = ctx.getString(R.string.share_import_op_desc, label)
                val cs =
                    remember(snap, effectiveMode, selectedExistingSem, sem, imported, applySemesterMeta, replaceImported, effectiveRefName, autoPrimaryName, newSemId, desc) {
                        SharedTimetable.planImportForDestination(
                            snapshot = snap,
                            mode = effectiveMode,
                            existingSemester = selectedExistingSem,
                            baseFallbackSemester = sem ?: selectedExistingSem,
                            imported = imported,
                            now = now,
                            description = desc,
                            newSemesterId = newSemId,
                            referenceName = effectiveRefName,
                            autoPrimaryName = autoPrimaryName,
                            fallbackWeek1Monday = todayMonday,
                            applySemesterMetadata = applySemesterMeta,
                            replaceImported = replaceImported,
                        )
                    }

                MintCard {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.share_import_summary, imported.courses.size, imported.exceptions.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (effectiveMode == ImportTargetMode.EXISTING_SEMESTER && selectedExistingSem != null && imported.maxWeek > selectedExistingSem.totalWeeks && !applySemesterMeta) {
                        Text(
                            stringResource(R.string.import_weeks_exceed, imported.maxWeek, selectedExistingSem.totalWeeks),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                ImportDestinationSection(
                    activeSemesters = activeSemesters,
                    mode = effectiveMode,
                    onModeChange = { targetMode = it },
                    selectedSemesterId = selectedExistingSem?.id,
                    onSelectedSemesterIdChange = { selectedSemesterId = it },
                    referenceName = referenceName,
                    onReferenceNameChange = { referenceName = it },
                    replaceImported = replaceImported,
                    onReplaceImportedChange = { replaceImported = it },
                    autoPrimaryName = autoPrimaryName,
                    autoPrimaryWeek1 = imported.suggestedWeek1Monday ?: todayMonday,
                )

                if (effectiveMode == ImportTargetMode.EXISTING_SEMESTER && selectedExistingSem != null) {
                    val hasMeta =
                        (imported.suggestedWeek1Monday != null && imported.suggestedWeek1Monday != selectedExistingSem.week1Monday) ||
                            (imported.suggestedTotalWeeks != null && imported.suggestedTotalWeeks != selectedExistingSem.totalWeeks) ||
                            imported.suggestedPeriods.isNotEmpty()
                    if (hasMeta) {
                        val parts =
                            buildList {
                                imported.suggestedWeek1Monday?.let { add(ctx.getString(R.string.import_meta_week1, ctx.fullDate(it))) }
                                imported.suggestedTotalWeeks?.let { add(ctx.getString(R.string.import_meta_weeks, it)) }
                                if (imported.suggestedPeriods.isNotEmpty()) add(ctx.getString(R.string.import_meta_periods, imported.suggestedPeriods.size))
                            }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.share_import_apply_semester), style = MaterialTheme.typography.bodyMedium)
                                if (parts.isNotEmpty()) {
                                    Text(
                                        stringResource(R.string.import_wakeup_meta_detail, parts.joinToString(" · ")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Switch(applySemesterMeta, { applySemesterMeta = it })
                        }
                    }
                }

                warnings.take(5).forEach { w ->
                    Text("· $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                if (cs.isEmpty) {
                    Text(stringResource(R.string.import_nothing_new), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        stringResource(R.string.changes_breakdown, cs.addCount, cs.modifyCount, cs.removeCount),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (effectiveMode != ImportTargetMode.NEW_REFERENCE) {
                        Button(
                            onClick = {
                                app.advanced.stagePreview(cs, showOnTimetable = true)
                                nav.tab = Tab.TIMETABLE
                                nav.clearToRoot()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.shift_preview_on_timetable)) }
                    }
                    if (effectiveMode == ImportTargetMode.NEW_REFERENCE) {
                        Button(
                            onClick = {
                                actions.feedback(FeedbackEvent.SUCCESS)
                                actions.commit(cs, ctx.getString(R.string.imported_toast))
                                nav.tab = Tab.TIMETABLE
                                nav.clearToRoot()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.import_reference_apply)) }
                    } else {
                        FilledTonalButton(
                            onClick = {
                                actions.feedback(FeedbackEvent.SUCCESS)
                                actions.commit(cs, ctx.getString(R.string.imported_toast))
                                nav.tab = Tab.TIMETABLE
                                nav.clearToRoot()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.apply_changes)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportDestinationSection(
    activeSemesters: List<Semester>,
    mode: ImportTargetMode,
    onModeChange: (ImportTargetMode) -> Unit,
    selectedSemesterId: String?,
    onSelectedSemesterIdChange: (String) -> Unit,
    referenceName: String,
    onReferenceNameChange: (String) -> Unit,
    replaceImported: Boolean,
    onReplaceImportedChange: (Boolean) -> Unit,
    autoPrimaryName: String,
    autoPrimaryWeek1: LocalDate,
) {
    val ctx = LocalContext.current
    FormSection(stringResource(R.string.import_destination_title)) {
        if (activeSemesters.isEmpty()) {
            SegmentedPill(
                options =
                    listOf(
                        ImportTargetMode.AUTO_PRIMARY to stringResource(R.string.import_destination_auto_primary),
                        ImportTargetMode.NEW_REFERENCE to stringResource(R.string.import_destination_new_reference),
                    ),
                selected = mode,
                onSelect = onModeChange,
            )
            if (mode == ImportTargetMode.AUTO_PRIMARY) {
                Text(
                    stringResource(R.string.import_auto_semester_hint, autoPrimaryName, ctx.fullDate(autoPrimaryWeek1)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FieldText(
                    label = stringResource(R.string.import_reference_name_label),
                    value = referenceName,
                    onChange = onReferenceNameChange,
                )
                Text(
                    stringResource(R.string.import_as_reference_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            SegmentedPill(
                options =
                    listOf(
                        ImportTargetMode.NEW_REFERENCE to stringResource(R.string.import_destination_new_reference),
                        ImportTargetMode.EXISTING_SEMESTER to stringResource(R.string.import_destination_existing),
                    ),
                selected = mode,
                onSelect = onModeChange,
            )
            if (mode == ImportTargetMode.NEW_REFERENCE) {
                FieldText(
                    label = stringResource(R.string.import_reference_name_label),
                    value = referenceName,
                    onChange = onReferenceNameChange,
                )
                Text(
                    stringResource(R.string.import_as_reference_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (activeSemesters.size > 1) {
                    FlatOptionGroup<String?>(
                        options =
                            activeSemesters.map { semester ->
                                val label =
                                    when {
                                        semester.isReference -> ctx.getString(R.string.import_destination_semester_ref_tag, semester.name)
                                        semester.isCurrent -> ctx.getString(R.string.import_destination_semester_current_tag, semester.name)
                                        else -> semester.name
                                    }
                                semester.id to label
                            },
                        selected = selectedSemesterId,
                        onSelect = { id -> id?.let(onSelectedSemesterIdChange) },
                    )
                }
                SegmentedPill(
                    options =
                        listOf(
                            false to stringResource(R.string.import_conflict_merge),
                            true to stringResource(R.string.import_conflict_replace),
                        ),
                    selected = replaceImported,
                    onSelect = onReplaceImportedChange,
                )
                Text(
                    stringResource(if (replaceImported) R.string.import_conflict_replace_desc else R.string.import_conflict_merge_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
