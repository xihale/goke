package app.goke.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.GokeApp
import app.goke.R
import app.goke.core.change.ChangeSet
import app.goke.core.change.SnapshotDiff
import app.goke.core.change.Unify
import app.goke.core.export.BackupArchive
import app.goke.core.export.BackupArchiveLimitException
import app.goke.core.export.ExportBundle
import app.goke.core.export.SharedTimetable
import app.goke.core.export.SharedTimetableImport
import app.goke.core.export.SharedTimetablePayload
import app.goke.core.export.UnsupportedBackupVersionException
import app.goke.core.importer.CourseCsvImporter
import app.goke.core.importer.EasHtmlTimetableImporter
import app.goke.core.importer.IcsCalendar
import app.goke.core.importer.IcsImporter
import app.goke.core.importer.IcsParser
import app.goke.core.importer.ImportPlanner
import app.goke.core.importer.ImportResult
import app.goke.core.importer.ImportTargetMode
import app.goke.core.importer.ParsedShiftSchedule
import app.goke.core.importer.ShiftCsvImporter
import app.goke.core.importer.WakeUpImport
import app.goke.core.importer.WakeUpImporter
import app.goke.core.importer.XlsxTimetableImporter
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.time.SemesterCalendar
import app.goke.core.util.Ids
import app.goke.data.Attachments
import app.goke.data.AutoBackup
import app.goke.debug.DebugHooks
import app.goke.share.ShareException
import app.goke.share.ShareQrDecoder
import app.goke.share.Sharing
import app.goke.share.TimetableShareClient
import app.goke.share.TimetableShareManager
import app.goke.ui.Actions
import app.goke.ui.ClipboardReadResult
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Route
import app.goke.ui.Tab
import app.goke.ui.components.AnimatedErrorBanner
import app.goke.ui.components.ChangeList
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.EmptyState
import app.goke.ui.components.ErrorMessageMapper
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FieldText
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.FormSection
import app.goke.ui.components.ImportDiagnosticMapper
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.MintCard
import app.goke.ui.components.MintContentSwap
import app.goke.ui.components.MintErrorBanner
import app.goke.ui.components.MintLinearProgressIndicator
import app.goke.ui.components.MintProgressIndicator
import app.goke.ui.components.MintScreen
import app.goke.ui.components.NavRow
import app.goke.ui.components.SegmentedPill
import app.goke.ui.components.SwitchRow
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintAnimateItem
import app.goke.ui.components.mintClickable
import app.goke.ui.components.openAppDetailsSettings
import app.goke.ui.components.rememberRuntimePermissionRequester
import app.goke.ui.fullDate
import app.goke.ui.icons.Cloud
import app.goke.ui.icons.DeleteOutline
import app.goke.ui.icons.DeleteSweep
import app.goke.ui.icons.History
import app.goke.ui.icons.Image
import app.goke.ui.icons.IosShare
import app.goke.ui.icons.QrCodeScanner
import app.goke.ui.icons.Restore
import app.goke.ui.icons.UploadFile
import app.goke.ui.liveSnapshot
import app.goke.ui.readClipboardTextSafely
import app.goke.ui.settingsState
import app.goke.ui.theme.MintTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

internal const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
internal const val MAX_IMPORT_BYTES = 10 * 1024 * 1024

private val BACKUP_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

internal sealed class BackupLoadException(
    cause: Throwable? = null,
) : Exception(cause) {
    class TooLarge(
        val isZip: Boolean = false,
        val limitKind: BackupArchiveLimitException.LimitKind? = null,
        cause: Throwable? = null,
    ) : BackupLoadException(cause)

    class InvalidFormat(
        cause: Throwable? = null,
    ) : BackupLoadException(cause)

    class UnsupportedVersion(
        val version: Int,
        cause: Throwable? = null,
    ) : BackupLoadException(cause)

    class IoError(
        cause: Throwable? = null,
    ) : BackupLoadException(cause)
}

private class PreSnapshotFailedException(
    cause: Throwable,
) : Exception(cause)

private const val BACKUP_STAGING_DIR = "backup-staging"

internal fun backupStagingDir(ctx: Context): File = File(ctx.cacheDir, BACKUP_STAGING_DIR).apply { mkdirs() }

internal fun sweepStaleStagedBackups(stagingDir: File) {
    if (!stagingDir.isDirectory) return
    stagingDir.listFiles()?.forEach { file ->
        if (file.isFile) {
            file.delete()
        }
    }
}

internal fun deleteStagedZipFile(file: File?) {
    if (file != null && file.exists()) {
        file.delete()
    }
}

private fun defaultBackupStagingDir(): File = File(System.getProperty("java.io.tmpdir"), "goke-$BACKUP_STAGING_DIR").apply { mkdirs() }

private fun mapBackupParseException(e: Throwable): Throwable =
    when (e) {
        is BackupLoadException -> e
        is BackupArchiveLimitException -> BackupLoadException.TooLarge(isZip = true, limitKind = e.limitKind, cause = e)
        is UnsupportedBackupVersionException -> BackupLoadException.UnsupportedVersion(e.foundVersion, e)
        is SerializationException -> BackupLoadException.InvalidFormat(e)
        is IllegalArgumentException -> BackupLoadException.InvalidFormat(e)
        is IllegalStateException -> BackupLoadException.InvalidFormat(e)
        is IOException -> BackupLoadException.IoError(e)
        is SecurityException -> BackupLoadException.IoError(e)
        else -> e
    }

private fun spoolZipStreamToStagingFile(
    input: InputStream,
    stagingDir: File,
    maxZipBytes: Long,
): File {
    stagingDir.mkdirs()
    sweepStaleStagedBackups(stagingDir)
    val stagedFile = File(stagingDir, "staged-${UUID.randomUUID()}.zip")
    try {
        var total = 0L
        BufferedOutputStream(stagedFile.outputStream()).use { out ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxZipBytes) {
                    throw BackupLoadException.TooLarge(
                        isZip = true,
                        limitKind = BackupArchiveLimitException.LimitKind.TOTAL_BYTES,
                    )
                }
                out.write(buf, 0, n)
            }
        }
        return stagedFile
    } catch (e: BackupLoadException) {
        stagedFile.delete()
        throw e
    } catch (e: IOException) {
        stagedFile.delete()
        throw BackupLoadException.IoError(e)
    } catch (e: SecurityException) {
        stagedFile.delete()
        throw BackupLoadException.IoError(e)
    }
}

internal data class StagedBackupArchive(
    val bundle: ExportBundle,
    val stagedZipFile: File? = null,
    val attachmentNames: Set<String> = emptySet(),
)

internal data class RestorePreview(
    val fileName: String,
    val bundle: ExportBundle,
    val stagedZipFile: File? = null,
    val attachmentNames: Set<String> = emptySet(),
)

internal fun parseBackupArchiveStream(
    input: InputStream,
    maxBytes: Int = MAX_BACKUP_BYTES,
    stagingDir: File? = null,
    maxZipBytes: Long = BackupArchive.DEFAULT_MAX_TOTAL_BYTES,
): StagedBackupArchive {
    val buffered = BufferedInputStream(input)
    val isZip =
        try {
            buffered.mark(4)
            val header = ByteArray(4)
            var headerLen = 0
            while (headerLen < header.size) {
                val n = buffered.read(header, headerLen, header.size - headerLen)
                if (n <= 0) break
                headerLen += n
            }
            buffered.reset()
            headerLen == 4 && BackupArchive.isZipHeader(header)
        } catch (e: IOException) {
            throw BackupLoadException.IoError(e)
        } catch (e: SecurityException) {
            throw BackupLoadException.IoError(e)
        }

    if (isZip) {
        val targetDir = stagingDir ?: defaultBackupStagingDir()
        val streamLimit = maxOf(maxBytes.toLong(), maxZipBytes)
        val stagedFile = spoolZipStreamToStagingFile(buffered, targetDir, streamLimit)
        return try {
            val summary = BackupArchive.inspectZip(stagedFile, maxJsonBytes = maxBytes)
            val keepFile =
                if (summary.attachmentNames.isEmpty()) {
                    deleteStagedZipFile(stagedFile)
                    null
                } else {
                    stagedFile
                }
            StagedBackupArchive(
                bundle = summary.bundle,
                stagedZipFile = keepFile,
                attachmentNames = summary.attachmentNames,
            )
        } catch (e: Throwable) {
            deleteStagedZipFile(stagedFile)
            throw mapBackupParseException(e)
        }
    }

    val rawBytes =
        try {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = buffered.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
                if (total > maxBytes.toLong()) {
                    throw BackupLoadException.TooLarge(
                        isZip = false,
                        limitKind = BackupArchiveLimitException.LimitKind.JSON_BYTES,
                    )
                }
            }
            out.toByteArray()
        } catch (e: BackupLoadException) {
            throw e
        } catch (e: IOException) {
            throw BackupLoadException.IoError(e)
        } catch (e: SecurityException) {
            throw BackupLoadException.IoError(e)
        }
    return try {
        StagedBackupArchive(bundle = ExportBundle.fromJson(rawBytes.toString(Charsets.UTF_8)))
    } catch (e: Throwable) {
        throw mapBackupParseException(e)
    }
}

internal fun backupLoadErrorMessage(
    ctx: Context,
    error: Throwable,
): String =
    when (error) {
        is BackupLoadException.TooLarge -> {
            val limitText =
                when (error.limitKind) {
                    BackupArchiveLimitException.LimitKind.ENTRIES -> {
                        ctx.getString(R.string.restore_limit_entries, BackupArchive.MAX_ENTRIES)
                    }

                    BackupArchiveLimitException.LimitKind.JSON_BYTES -> {
                        "16 MB"
                    }

                    BackupArchiveLimitException.LimitKind.ATTACHMENT_BYTES -> {
                        "20 MB"
                    }

                    BackupArchiveLimitException.LimitKind.TOTAL_BYTES -> {
                        "200 MB"
                    }

                    null -> {
                        if (error.isZip) "200 MB" else "16 MB"
                    }
                }
            ctx.getString(R.string.restore_failed_too_large, limitText)
        }

        is BackupLoadException.InvalidFormat -> {
            ctx.getString(R.string.restore_failed_invalid_json)
        }

        is BackupLoadException.UnsupportedVersion -> {
            ctx.getString(R.string.restore_failed_unsupported_version, error.version)
        }

        is BackupLoadException.IoError, is IOException -> {
            ctx.getString(R.string.restore_failed_io)
        }

        else -> {
            ctx.getString(R.string.restore_failed)
        }
    }

internal data class BackupMergeResult(
    val changeSet: ChangeSet,
    val failedAttachments: Int = 0,
)

internal data class BackupReplaceResult(
    val failedAttachments: Int = 0,
)

internal fun extractBackupAttachments(
    stagedZipFile: File?,
    attachmentNames: Set<String>,
    writeAttachmentStream: (String, InputStream) -> Boolean,
): Int {
    if (attachmentNames.isEmpty()) return 0
    val zipFile = stagedZipFile ?: return attachmentNames.size
    if (!zipFile.isFile) return attachmentNames.size
    return BackupArchive.extractAttachments(
        file = zipFile,
        targetNames = attachmentNames,
        onEntry = writeAttachmentStream,
    )
}

internal suspend fun executeBackupMerge(
    ctx: Context,
    app: GokeApp,
    actions: Actions,
    preview: RestorePreview,
    mergeDescription: String,
    writeAttachmentStream: (String, InputStream) -> Boolean = { fileName, input ->
        Attachments.writeStream(ctx, fileName, input)
    },
): BackupMergeResult {
    val current = app.repo.snapshot.value
    val cs =
        withContext(Dispatchers.Default) {
            buildBackupMergeChangeSet(
                current = current,
                incoming = preview.bundle.snapshot,
                description = mergeDescription,
            )
        }
    if (cs.isEmpty) {
        withContext(Dispatchers.IO) { deleteStagedZipFile(preview.stagedZipFile) }
        return BackupMergeResult(changeSet = cs, failedAttachments = 0)
    }
    val failedAttachments =
        withContext(Dispatchers.IO) {
            try {
                extractBackupAttachments(preview.stagedZipFile, preview.attachmentNames, writeAttachmentStream)
            } finally {
                deleteStagedZipFile(preview.stagedZipFile)
            }
        }
    val toastMsg =
        if (failedAttachments > 0) {
            ctx.getString(R.string.restore_merged_partial_attachments_toast, cs.changes.size, failedAttachments)
        } else {
            ctx.getString(R.string.restore_merged_toast, cs.changes.size)
        }
    actions.commit(
        cs,
        toastMsg,
        undoable = true,
    )
    return BackupMergeResult(changeSet = cs, failedAttachments = failedAttachments)
}

internal suspend fun executeBackupReplace(
    ctx: Context,
    app: GokeApp,
    preview: RestorePreview,
    skipPreSnapshot: Boolean = false,
    writeAttachmentStream: (String, InputStream) -> Boolean = { fileName, input ->
        Attachments.writeStream(ctx, fileName, input)
    },
    pruneOrphans: (Snapshot) -> Int = { snap ->
        Attachments.pruneOrphans(ctx, snap)
    },
): BackupReplaceResult {
    val beforeReplace: (suspend (Snapshot) -> Unit)? =
        if (skipPreSnapshot) {
            null
        } else {
            { current ->
                val saved = AutoBackup.savePreRestoreSnapshot(ctx, current)
                saved.exceptionOrNull()?.let { throw PreSnapshotFailedException(it) }
            }
        }
    app.repo.replaceAll(preview.bundle.snapshot, beforeReplace = beforeReplace)
    val failedAttachments =
        withContext(Dispatchers.IO) {
            try {
                val failed = extractBackupAttachments(preview.stagedZipFile, preview.attachmentNames, writeAttachmentStream)
                pruneOrphans(preview.bundle.snapshot)
                failed
            } finally {
                deleteStagedZipFile(preview.stagedZipFile)
            }
        }
    return BackupReplaceResult(failedAttachments = failedAttachments)
}

internal fun buildBackupMergeChangeSet(
    current: Snapshot,
    incoming: Snapshot,
    description: String,
    now: Long = System.currentTimeMillis(),
    id: String = Ids.next(),
): ChangeSet {
    val incomingLive = incoming.live().allRecords().map { it.withMeta(now, null) }
    val merged = current.putAll(incomingLive)
    val changes = SnapshotDiff.diff(current, merged)
    return ChangeSet(
        id = id,
        description = description,
        source = Source.IMPORT,
        createdAt = now,
        changes = changes,
    )
}

private fun formatBackupTimestamp(millis: Long): String =
    Instant
        .ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault())
        .format(BACKUP_TIME_FORMATTER)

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

@Composable
fun DataScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val st = settingsState()
    var restorePreview by remember { mutableStateOf<RestorePreview?>(null) }
    var confirmReplace by remember { mutableStateOf<RestorePreview?>(null) }
    var snapshotFailedReplace by remember { mutableStateOf<RestorePreview?>(null) }
    var deleteTarget by remember { mutableStateOf<AutoBackup.LocalBackupEntry?>(null) }
    var localBackups by remember { mutableStateOf<List<AutoBackup.LocalBackupEntry>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun refreshLocalBackups() {
        scope.launch {
            localBackups = withContext(Dispatchers.IO) { AutoBackup.listBackups(ctx) }
        }
    }

    LaunchedEffect(Unit) {
        localBackups = withContext(Dispatchers.IO) { AutoBackup.listBackups(ctx) }
    }

    DisposableEffect(restorePreview?.stagedZipFile) {
        val stagedFile = restorePreview?.stagedZipFile
        onDispose {
            deleteStagedZipFile(stagedFile)
        }
    }

    fun loadBackupFromUri(uri: Uri) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val preview =
                    withContext(Dispatchers.IO) {
                        val name = readName(ctx, uri).ifBlank { resources.getString(R.string.restore_json) }
                        val stream = ctx.contentResolver.openInputStream(uri) ?: throw BackupLoadException.IoError()
                        val archive =
                            stream.use {
                                parseBackupArchiveStream(
                                    input = it,
                                    maxBytes = MAX_BACKUP_BYTES,
                                    stagingDir = backupStagingDir(ctx),
                                )
                            }
                        RestorePreview(name, archive.bundle, archive.stagedZipFile, archive.attachmentNames)
                    }
                restorePreview = preview
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                actions.toast(backupLoadErrorMessage(ctx, e))
            } finally {
                busy = false
            }
        }
    }

    fun loadBackupFromFile(file: File) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val preview =
                    withContext(Dispatchers.IO) {
                        if (!file.exists()) throw BackupLoadException.IoError()
                        val archive =
                            file.inputStream().use {
                                parseBackupArchiveStream(
                                    input = it,
                                    maxBytes = MAX_BACKUP_BYTES,
                                    stagingDir = backupStagingDir(ctx),
                                )
                            }
                        RestorePreview(file.name, archive.bundle, archive.stagedZipFile, archive.attachmentNames)
                    }
                restorePreview = preview
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                actions.toast(backupLoadErrorMessage(ctx, e))
            } finally {
                busy = false
            }
        }
    }

    fun performMerge(preview: RestorePreview) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val desc = resources.getString(R.string.restore_merge_op_desc, preview.fileName)
                val result = executeBackupMerge(ctx, app, actions, preview, desc)
                if (result.changeSet.isEmpty) {
                    actions.toast(resources.getString(R.string.restore_merge_noop))
                } else {
                    actions.feedback(FeedbackEvent.SUCCESS)
                    restorePreview = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                actions.toast(resources.getString(R.string.restore_failed))
            } finally {
                busy = false
            }
        }
    }

    fun performReplace(
        preview: RestorePreview,
        skipPreSnapshot: Boolean = false,
    ) {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val result = executeBackupReplace(ctx, app, preview, skipPreSnapshot = skipPreSnapshot)
                localBackups = withContext(Dispatchers.IO) { AutoBackup.listBackups(ctx) }
                restorePreview = null
                actions.feedback(FeedbackEvent.SUCCESS)
                val toastMsg =
                    if (result.failedAttachments > 0) {
                        resources.getString(R.string.restored_partial_attachments_toast, result.failedAttachments)
                    } else {
                        resources.getString(R.string.restored_toast)
                    }
                actions.toast(toastMsg)
            } catch (e: CancellationException) {
                throw e
            } catch (_: PreSnapshotFailedException) {
                snapshotFailedReplace = preview
            } catch (_: Throwable) {
                actions.toast(resources.getString(R.string.restore_failed))
            } finally {
                busy = false
            }
        }
    }

    fun performManualBackup() {
        if (busy) return
        scope.launch {
            busy = true
            try {
                val result =
                    withContext(Dispatchers.IO) {
                        AutoBackup.saveManualBackup(
                            ctx = ctx,
                            snap = app.repo.snapshot.value,
                            keep = st.backupKeep,
                        )
                    }
                val savedFile = result.getOrNull()
                if (savedFile != null) {
                    localBackups = withContext(Dispatchers.IO) { AutoBackup.listBackups(ctx) }
                    actions.feedback(FeedbackEvent.SUCCESS)
                    actions.toast(resources.getString(R.string.backup_now_saved_toast, savedFile.name))
                } else {
                    actions.toast(resources.getString(R.string.backup_now_failed_toast))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                actions.toast(resources.getString(R.string.backup_now_failed_toast))
            } finally {
                busy = false
            }
        }
    }

    val pickBackup =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                loadBackupFromUri(uri)
            }
        }

    MintScreen(title = stringResource(R.string.data_title), onBack = onBack) {
        Column(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = busy,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "data-backup-progress",
            ) {
                MintLinearProgressIndicator(Modifier.fillMaxWidth())
            }
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "cloud_sync") {
                    val syncStatus = calendarSyncStatusSummary()
                    ExpressiveGroup(title = stringResource(R.string.data_section_cloud_sync)) {
                        item {
                            NavRow(
                                stringResource(R.string.cal_sync_title),
                                stringResource(R.string.data_cloud_sync_desc),
                                Icons.Rounded.Cloud,
                                trailing = syncStatus,
                            ) {
                                nav.push(Route.CalendarSync)
                            }
                        }
                    }
                }
                item(key = "import") {
                    ExpressiveGroup(title = stringResource(R.string.section_import)) {
                        item {
                            NavRow(stringResource(R.string.import_file), null, Icons.Rounded.UploadFile) { nav.push(Route.Import(null)) }
                        }
                        item {
                            NavRow(stringResource(R.string.share_import_title), null, Icons.Rounded.Share) { nav.push(Route.ShareImport()) }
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
                                    enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                                    exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.effects()),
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
                        item {
                            NavRow(
                                stringResource(R.string.backup_now),
                                null,
                                Icons.Rounded.AddCircle,
                                enabled = !busy,
                            ) {
                                performManualBackup()
                            }
                        }
                    }
                }
                item(key = "local_backups") {
                    ExpressiveGroup(
                        modifier = mintAnimateItem().animateContentSize(MintTheme.spec()),
                        title = stringResource(R.string.section_local_backups),
                    ) {
                        if (localBackups.isEmpty()) {
                            item {
                                Text(
                                    text = stringResource(R.string.local_backups_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            }
                        } else {
                            for (entry in localBackups) {
                                item {
                                    LocalBackupRow(
                                        entry = entry,
                                        enabled = !busy,
                                        onRestore = { loadBackupFromFile(entry.file) },
                                        onShare = {
                                            if (!busy) {
                                                scope.launch {
                                                    busy = true
                                                    try {
                                                        Sharing.share(ctx, entry.file, Sharing.MIME_JSON)
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Throwable) {
                                                        actions.toast(resources.getString(R.string.export_failed))
                                                    } finally {
                                                        busy = false
                                                    }
                                                }
                                            }
                                        },
                                        onDelete = { deleteTarget = entry },
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "export") {
                    ExpressiveGroup(title = stringResource(R.string.section_export)) {
                        item {
                            NavRow(
                                stringResource(R.string.timetable_export_quick_share),
                                null,
                                Icons.Rounded.IosShare,
                                trailing = stringResource(R.string.share_experimental_tag),
                                enabled = !busy,
                            ) {
                                nav.push(Route.TimetableShare())
                            }
                        }
                        item {
                            NavRow(
                                stringResource(R.string.timetable_export_xlsx),
                                null,
                                Icons.Rounded.IosShare,
                                enabled = !busy,
                            ) {
                                if (busy) return@NavRow
                                scope.launch {
                                    busy = true
                                    try {
                                        val curSnap = app.repo.snapshot.value
                                        if (curSnap.live().currentSemester == null) {
                                            actions.toast(resources.getString(R.string.timetable_export_no_semester))
                                            return@launch
                                        }
                                        val shareName =
                                            app.timetableShare.state.value.displayName
                                                .takeIf { it.isNotBlank() }
                                        val f =
                                            withContext(Dispatchers.IO) {
                                                Sharing.exportTimetableXlsx(ctx, curSnap, showTeacher = st.showTeacher, displayName = shareName)
                                            }
                                        if (f != null) {
                                            Sharing.share(ctx, f, Sharing.MIME_XLSX)
                                        } else {
                                            actions.toast(resources.getString(R.string.timetable_export_no_semester))
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        actions.toast(resources.getString(R.string.export_failed))
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                        item {
                            NavRow(stringResource(R.string.export_ics), null, Icons.Rounded.IosShare, enabled = !busy) {
                                if (busy) return@NavRow
                                scope.launch {
                                    busy = true
                                    try {
                                        val curSnap = app.repo.snapshot.value
                                        val f = withContext(Dispatchers.IO) { Sharing.exportIcs(ctx, curSnap) }
                                        Sharing.share(ctx, f, Sharing.MIME_ICS)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        actions.toast(resources.getString(R.string.export_failed))
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                        item {
                            NavRow(stringResource(R.string.export_image), null, Icons.Rounded.Image, enabled = !busy) {
                                if (busy) return@NavRow
                                scope.launch {
                                    busy = true
                                    try {
                                        val curSnap = app.repo.snapshot.value
                                        val sem = curSnap.live().currentSemester
                                        if (sem == null) {
                                            actions.toast(resources.getString(R.string.timetable_export_no_semester))
                                            return@launch
                                        }
                                        val week = SemesterCalendar(sem).currentWeek(LocalDate.now())
                                        val f = withContext(Dispatchers.Default) { Sharing.exportTimetableImage(ctx, curSnap, st, week) }
                                        if (f != null) Sharing.share(ctx, f, Sharing.MIME_PNG) else actions.toast(resources.getString(R.string.export_failed))
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        actions.toast(resources.getString(R.string.export_failed))
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                        item {
                            NavRow(stringResource(R.string.export_json), null, Icons.Rounded.IosShare, enabled = !busy) {
                                if (busy) return@NavRow
                                scope.launch {
                                    busy = true
                                    try {
                                        val (f, mime) = withContext(Dispatchers.IO) { Sharing.exportBackupBundle(ctx, app.repo.snapshot.value) }
                                        Sharing.share(ctx, f, mime)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        actions.toast(resources.getString(R.string.export_failed))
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
                                if (!busy) {
                                    pickBackup.launch(arrayOf("application/json", "application/zip", "text/plain", "application/octet-stream", "*/*"))
                                }
                            }
                        }
                        item {
                            TrashNavRow { nav.push(Route.Trash) }
                        }
                    }
                }
                item(key = "demo_data") {
                    DebugHooks.DataScreenExtra()
                }
            }
        }
    }

    restorePreview?.let { preview ->
        RestorePreviewSheet(
            preview = preview,
            busy = busy,
            onDismiss = {
                if (!busy) {
                    deleteStagedZipFile(preview.stagedZipFile)
                    restorePreview = null
                }
            },
            onMerge = { performMerge(preview) },
            onRequestReplace = { confirmReplace = preview },
        )
    }

    confirmReplace?.let { preview ->
        ConfirmDialog(
            title = stringResource(R.string.restore_confirm_title),
            text = stringResource(R.string.restore_confirm),
            confirm = stringResource(R.string.restore_action),
            onConfirm = { performReplace(preview, skipPreSnapshot = false) },
            onDismiss = { confirmReplace = null },
            danger = true,
        )
    }

    snapshotFailedReplace?.let { preview ->
        ConfirmDialog(
            title = stringResource(R.string.restore_pre_snapshot_failed_title),
            text = stringResource(R.string.restore_pre_snapshot_failed_desc),
            confirm = stringResource(R.string.restore_skip_snapshot_action),
            onConfirm = { performReplace(preview, skipPreSnapshot = true) },
            onDismiss = { snapshotFailedReplace = null },
            danger = true,
        )
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.local_backup_delete_title),
            text = stringResource(R.string.local_backup_delete_confirm, target.name),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) { AutoBackup.deleteBackup(target.file) }
                    refreshLocalBackups()
                    actions.toast(
                        resources.getString(
                            if (deleted) R.string.local_backup_deleted_toast else R.string.local_backup_delete_failed_toast,
                        ),
                    )
                }
            },
            onDismiss = { deleteTarget = null },
            danger = true,
        )
    }
}

@Composable
private fun LocalBackupRow(
    entry: AutoBackup.LocalBackupEntry,
    enabled: Boolean,
    onRestore: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    val kindLabel =
        stringResource(
            when (entry.kind) {
                AutoBackup.BackupKind.PRE_RESTORE -> R.string.local_backup_kind_pre_restore
                AutoBackup.BackupKind.MANUAL -> R.string.local_backup_kind_manual
                AutoBackup.BackupKind.AUTO -> R.string.local_backup_kind_auto
            },
        )
    val timeLabel = remember(entry.lastModifiedMs) { formatBackupTimestamp(entry.lastModifiedMs) }
    val sizeLabel = remember(entry.sizeBytes) { Formatter.formatShortFileSize(ctx, entry.sizeBytes) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .mintClickable(enabled = enabled, pressedScale = 0.98f, onClick = onRestore)
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (entry.kind == AutoBackup.BackupKind.PRE_RESTORE) Icons.Rounded.Restore else Icons.Rounded.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.local_backup_meta, kindLabel, timeLabel, sizeLabel),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRestore, enabled = enabled) {
            Icon(
                imageVector = Icons.Rounded.Restore,
                contentDescription = stringResource(R.string.local_backup_restore),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        IconButton(onClick = onShare, enabled = enabled) {
            Icon(
                imageVector = Icons.Rounded.IosShare,
                contentDescription = stringResource(R.string.share),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete, enabled = enabled) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun RestorePreviewSheet(
    preview: RestorePreview,
    busy: Boolean,
    onDismiss: () -> Unit,
    onMerge: () -> Unit,
    onRequestReplace: () -> Unit,
) {
    val bundle = preview.bundle
    val live = remember(bundle) { bundle.snapshot.live() }
    val exportedLabel = remember(bundle.exportedAt) { if (bundle.exportedAt > 0L) formatBackupTimestamp(bundle.exportedAt) else null }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.restore_preview_title),
                style = MaterialTheme.typography.titleLarge,
            )
            MintCard {
                Text(
                    text = stringResource(R.string.restore_preview_file_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_filename),
                    value = preview.fileName,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_source),
                    value = stringResource(R.string.restore_preview_source_value, bundle.app, bundle.version),
                )
                if (exportedLabel != null) {
                    PreviewInfoRow(
                        label = stringResource(R.string.restore_preview_exported_at),
                        value = exportedLabel,
                        tabular = true,
                    )
                }
            }
            MintCard {
                Text(
                    text = stringResource(R.string.restore_preview_stats_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(6.dp))
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_semesters),
                    value = live.semesters.size.toString(),
                    tabular = true,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_courses),
                    value = live.courses.size.toString(),
                    tabular = true,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_events),
                    value = live.events.size.toString(),
                    tabular = true,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_tasks),
                    value = live.tasks.size.toString(),
                    tabular = true,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_focus_sessions),
                    value = live.focusSessions.size.toString(),
                    tabular = true,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_task_templates),
                    value = live.taskTemplates.size.toString(),
                    tabular = true,
                )
                PreviewInfoRow(
                    label = stringResource(R.string.restore_preview_attachments),
                    value = preview.attachmentNames.size.toString(),
                    tabular = true,
                )
            }
            Text(
                text = stringResource(R.string.restore_merge_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onMerge,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.restore_merge_action))
            }
            FilledTonalButton(
                onClick = onRequestReplace,
                enabled = !busy,
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.restore_action))
            }
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
private fun PreviewInfoRow(
    label: String,
    value: String,
    tabular: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style =
                if (tabular) {
                    MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum")
                } else {
                    MaterialTheme.typography.bodyMedium
                },
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TrashNavRow(onOpen: () -> Unit) {
    val snap = liveSnapshot()
    val trashCount =
        remember(snap) {
            snap.semesters.count { it.deletedAt != null } +
                snap.courses.count { it.deletedAt != null } +
                snap.events.count { it.deletedAt != null } +
                snap.tasks.count { it.deletedAt != null } +
                snap.lists.count { it.deletedAt != null }
        }
    NavRow(
        stringResource(R.string.trash_title),
        null,
        Icons.Rounded.DeleteSweep,
        trailing = if (trashCount > 0) stringResource(R.string.trash_item_count, trashCount) else null,
        onClick = onOpen,
    )
}

private enum class IcsMode { COURSES, EVENTS }

internal sealed interface ImportState {
    data object Pick : ImportState

    data object Loading : ImportState

    data class Failed(
        val message: String,
    ) : ImportState

    data class Ready(
        val kind: Kind,
        val bytes: ByteArray?,
        val text: String?,
        val backupBundle: ExportBundle? = null,
        val stagedZipFile: File? = null,
        val attachmentNames: Set<String> = emptySet(),
        val sharedTimetable: SharedTimetablePayload? = null,
    ) : ImportState

    enum class Kind { XLSX, WAKEUP, ICS, COURSE_CSV, EAS_HTML, SHIFT_CSV, SHIFT_XLSX, BACKUP_JSON, BACKUP_ZIP, TIMETABLE_JSON }
}

internal fun loadImportUri(
    ctx: Context,
    uri: Uri,
    openStream: (Uri) -> InputStream? = { ctx.contentResolver.openInputStream(it) },
    nameResolver: (Uri) -> String = { readName(ctx, it) },
): Pair<String, ImportState> {
    val name = runCatching { nameResolver(uri) }.getOrDefault("")
    val state =
        runCatching {
            val raw = openStream(uri) ?: return name to ImportState.Failed(ctx.getString(R.string.import_failed))
            raw.use { stream ->
                loadImportStream(ctx, stream, name)
            }
        }.getOrElse { err ->
            ImportState.Failed(ErrorMessageMapper.mapMessage(ctx, err, R.string.import_failed))
        }
    return name to state
}

internal fun loadImportStream(
    ctx: Context,
    raw: InputStream,
    name: String,
    maxImportBytes: Int = MAX_IMPORT_BYTES,
    maxBackupJsonBytes: Int = MAX_BACKUP_BYTES,
    maxBackupZipBytes: Long = BackupArchive.DEFAULT_MAX_TOTAL_BYTES,
): ImportState {
    val tooLargeMsg = ctx.getString(R.string.import_failed)
    val unsupportedMsg = ctx.getString(R.string.import_unsupported_format)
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
    val isZip = headerLen == 4 && BackupArchive.isZipHeader(header)
    if (isZip) {
        val stagedFile =
            try {
                spoolZipStreamToStagingFile(
                    input = input,
                    stagingDir = backupStagingDir(ctx),
                    maxZipBytes = maxBackupZipBytes,
                )
            } catch (e: BackupLoadException) {
                return ImportState.Failed(backupLoadErrorMessage(ctx, e))
            }
        val summary =
            try {
                BackupArchive.inspectZipOrNull(stagedFile, maxJsonBytes = maxBackupJsonBytes)
            } catch (e: Throwable) {
                deleteStagedZipFile(stagedFile)
                return ImportState.Failed(backupLoadErrorMessage(ctx, mapBackupParseException(e)))
            }
        if (summary != null) {
            val keepFile =
                if (summary.attachmentNames.isEmpty()) {
                    deleteStagedZipFile(stagedFile)
                    null
                } else {
                    stagedFile
                }
            return ImportState.Ready(
                kind = ImportState.Kind.BACKUP_ZIP,
                bytes = null,
                text = null,
                backupBundle = summary.bundle,
                stagedZipFile = keepFile,
                attachmentNames = summary.attachmentNames,
            )
        }
        return try {
            if (stagedFile.length() > maxImportBytes.toLong()) {
                ImportState.Failed(tooLargeMsg)
            } else {
                val bytes = stagedFile.readBytes()
                val kind =
                    if (ShiftCsvImporter.looksLikeShiftXlsx(bytes)) {
                        ImportState.Kind.SHIFT_XLSX
                    } else {
                        ImportState.Kind.XLSX
                    }
                ImportState.Ready(kind, bytes, null)
            }
        } finally {
            deleteStagedZipFile(stagedFile)
        }
    }
    val bytes = readBytesBounded(input, maxImportBytes, tooLargeMsg)
    return if (EasHtmlTimetableImporter.looksLikeHtmlBytes(name, bytes)) {
        ImportState.Ready(ImportState.Kind.EAS_HTML, bytes, null)
    } else {
        val text = EasHtmlTimetableImporter.decodeTextBytes(bytes)
        classifyTextImport(
            name = name,
            text = text,
            unsupportedMessage = unsupportedMsg,
            unsupportedVersionMessage = { version ->
                ctx.getString(R.string.restore_failed_unsupported_version, version)
            },
        )
    }
}

internal fun classifyTextImport(
    name: String,
    text: String,
    unsupportedMessage: String,
    unsupportedVersionMessage: (Int) -> String = { unsupportedMessage },
): ImportState =
    when {
        CourseCsvImporter.looksLikeCourseCsv(text) -> {
            ImportState.Ready(ImportState.Kind.COURSE_CSV, null, text)
        }

        EasHtmlTimetableImporter.looksLikeHtml(name, text) -> {
            ImportState.Ready(ImportState.Kind.EAS_HTML, null, text)
        }

        ShiftCsvImporter.looksLikeShiftCsv(text) -> {
            ImportState.Ready(ImportState.Kind.SHIFT_CSV, null, text)
        }

        WakeUpImporter.looksLikeWakeUp(text) || name.endsWith(".wakeup_schedule", ignoreCase = true) -> {
            ImportState.Ready(ImportState.Kind.WAKEUP, null, text)
        }

        text.contains("BEGIN:VCALENDAR") || name.endsWith(".ics", ignoreCase = true) -> {
            ImportState.Ready(ImportState.Kind.ICS, null, text)
        }

        else -> {
            val sharedPayload =
                try {
                    SharedTimetable.fromJson(text)
                } catch (_: SerializationException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: IllegalStateException) {
                    null
                }
            if (sharedPayload != null && sharedPayload.schema == SharedTimetablePayload.SCHEMA_V1) {
                ImportState.Ready(ImportState.Kind.TIMETABLE_JSON, null, text, sharedTimetable = sharedPayload)
            } else {
                try {
                    val bundle = ExportBundle.fromJson(text)
                    ImportState.Ready(ImportState.Kind.BACKUP_JSON, null, text, backupBundle = bundle)
                } catch (e: UnsupportedBackupVersionException) {
                    ImportState.Failed(unsupportedVersionMessage(e.foundVersion))
                } catch (_: SerializationException) {
                    ImportState.Failed(unsupportedMessage)
                } catch (_: IllegalArgumentException) {
                    ImportState.Failed(unsupportedMessage)
                } catch (_: IllegalStateException) {
                    ImportState.Failed(unsupportedMessage)
                }
            }
        }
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
    targetSemesterId: String? = null,
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val snap = liveSnapshot()
    val settings = settingsState()
    val shareState by app.timetableShare.state.collectAsStateWithLifecycle()
    val activeSemesters =
        remember(snap.semesters) {
            snap.semesters
                .filter { it.deletedAt == null }
                .sortedWith(compareByDescending<Semester> { it.isCurrent }.thenBy { it.isReference }.thenByDescending { it.week1Monday })
        }
    val sem =
        targetSemesterId?.let { id -> activeSemesters.firstOrNull { it.id == id } }
            ?: snap.currentSemester
    var state by remember { mutableStateOf<ImportState>(if (uri == null) ImportState.Pick else ImportState.Loading) }
    DisposableEffect((state as? ImportState.Ready)?.stagedZipFile) {
        val stagedFile = (state as? ImportState.Ready)?.stagedZipFile
        onDispose {
            deleteStagedZipFile(stagedFile)
        }
    }
    var fileName by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(IcsMode.COURSES) }
    var useSuggestedWeek1 by remember { mutableStateOf(false) }
    var targetMode by remember {
        mutableStateOf(
            ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = false, targetSemesterId = targetSemesterId),
        )
    }
    var selectedSemesterId by remember {
        mutableStateOf<String?>(
            activeSemesters.firstOrNull { it.id == targetSemesterId }?.id
                ?: sem?.id
                ?: activeSemesters.firstOrNull()?.id,
        )
    }
    var replaceImported by remember { mutableStateOf(false) }
    var referenceName by remember { mutableStateOf("") }
    LaunchedEffect(activeSemesters, targetSemesterId) {
        if (activeSemesters.isEmpty()) {
            if (targetMode == ImportTargetMode.EXISTING_SEMESTER) {
                targetMode = ImportTargetMode.AUTO_PRIMARY
            }
            selectedSemesterId = null
        } else {
            if (targetMode == ImportTargetMode.AUTO_PRIMARY) {
                targetMode = ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = false, targetSemesterId = targetSemesterId)
            }
            if (selectedSemesterId == null || activeSemesters.none { it.id == selectedSemesterId }) {
                selectedSemesterId =
                    activeSemesters.firstOrNull { it.id == targetSemesterId }?.id
                        ?: sem?.id
                        ?: activeSemesters.first().id
            }
        }
    }

    fun load(u: Uri) {
        useSuggestedWeek1 = false
        state = ImportState.Loading
        scope.launch {
            val (name, loadedState) =
                withContext(Dispatchers.IO) {
                    loadImportUri(ctx, u)
                }
            fileName = name
            state = loadedState
        }
    }
    LaunchedEffect(uri) { if (uri != null) load(uri.toUri()) }
    val pickerMimes =
        arrayOf(
            "text/csv",
            "text/comma-separated-values",
            "text/tab-separated-values",
            "text/html",
            "application/json",
            "application/zip",
            "text/calendar",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/octet-stream",
            "*/*",
        )
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) load(u) }
    var exportingTemplate by remember { mutableStateOf(false) }

    fun exportCsvTemplate() {
        if (exportingTemplate) return
        exportingTemplate = true
        scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { Sharing.exportCourseCsvTemplate(ctx) }.getOrNull() }
            exportingTemplate = false
            if (file != null) {
                Sharing.share(ctx, file, Sharing.MIME_CSV)
            } else {
                actions.toast(resources.getString(R.string.import_csv_template_export_failed))
            }
        }
    }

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
            MintContentSwap(
                targetState = state,
                modifier = Modifier.fillMaxWidth(),
                contentKey = { it::class },
                label = "import-screen-state",
            ) { s ->
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when (s) {
                        ImportState.Pick -> {
                            ImportHubCards(
                                exportingTemplate = exportingTemplate,
                                onPickFile = { picker.launch(pickerMimes) },
                                onOpenShareImport = { nav.push(Route.ShareImport(targetSemesterId = targetSemesterId)) },
                                onDownloadTemplate = ::exportCsvTemplate,
                            )
                        }

                        ImportState.Loading -> {
                            Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { MintProgressIndicator() }
                        }

                        is ImportState.Failed -> {
                            val fallbackTitle = stringResource(R.string.import_failed)
                            val displayMessage = s.message.ifBlank { fallbackTitle }
                            MintErrorBanner(
                                title = fallbackTitle.takeIf { it != displayMessage },
                                message = displayMessage,
                                primaryActionLabel = stringResource(R.string.import_pick_again),
                                onPrimaryAction = { picker.launch(pickerMimes) },
                            )
                        }

                        is ImportState.Ready -> {
                            if ((s.kind == ImportState.Kind.BACKUP_JSON || s.kind == ImportState.Kind.BACKUP_ZIP) && s.backupBundle != null) {
                                val preview =
                                    remember(fileName, s.backupBundle, s.stagedZipFile, s.attachmentNames) {
                                        RestorePreview(
                                            fileName = fileName.ifBlank { resources.getString(R.string.restore_json) },
                                            bundle = s.backupBundle,
                                            stagedZipFile = s.stagedZipFile,
                                            attachmentNames = s.attachmentNames,
                                        )
                                    }
                                var backupBusy by remember(s) { mutableStateOf(false) }
                                var showBackupSheet by remember(s) { mutableStateOf(true) }
                                var confirmReplace by remember(s) { mutableStateOf<RestorePreview?>(null) }
                                var snapshotFailedReplace by remember(s) { mutableStateOf<RestorePreview?>(null) }

                                fun performBackupMerge(target: RestorePreview) {
                                    if (backupBusy) return
                                    scope.launch {
                                        backupBusy = true
                                        try {
                                            val desc = resources.getString(R.string.restore_merge_op_desc, target.fileName)
                                            val result = executeBackupMerge(ctx, app, actions, target, desc)
                                            if (result.changeSet.isEmpty) {
                                                actions.toast(resources.getString(R.string.restore_merge_noop))
                                            } else {
                                                actions.feedback(FeedbackEvent.SUCCESS)
                                                showBackupSheet = false
                                                onBack()
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            actions.toast(resources.getString(R.string.restore_failed))
                                        } finally {
                                            backupBusy = false
                                        }
                                    }
                                }

                                fun performBackupReplace(
                                    target: RestorePreview,
                                    skipPreSnapshot: Boolean = false,
                                ) {
                                    if (backupBusy) return
                                    scope.launch {
                                        backupBusy = true
                                        try {
                                            val result = executeBackupReplace(ctx, app, target, skipPreSnapshot = skipPreSnapshot)
                                            showBackupSheet = false
                                            actions.feedback(FeedbackEvent.SUCCESS)
                                            val toastMsg =
                                                if (result.failedAttachments > 0) {
                                                    resources.getString(R.string.restored_partial_attachments_toast, result.failedAttachments)
                                                } else {
                                                    resources.getString(R.string.restored_toast)
                                                }
                                            actions.toast(toastMsg)
                                            onBack()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: PreSnapshotFailedException) {
                                            snapshotFailedReplace = target
                                        } catch (_: Throwable) {
                                            actions.toast(resources.getString(R.string.restore_failed))
                                        } finally {
                                            backupBusy = false
                                        }
                                    }
                                }

                                MintCard {
                                    Text(preview.fileName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        stringResource(
                                            if (s.kind == ImportState.Kind.BACKUP_ZIP) {
                                                R.string.import_kind_backup_zip
                                            } else {
                                                R.string.import_kind_backup_json
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Button(
                                    enabled = !backupBusy,
                                    onClick = { showBackupSheet = true },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.restore_preview_title)) }
                                FilledTonalButton(
                                    enabled = !backupBusy,
                                    onClick = { picker.launch(pickerMimes) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.import_pick_again)) }

                                if (showBackupSheet) {
                                    RestorePreviewSheet(
                                        preview = preview,
                                        busy = backupBusy,
                                        onDismiss = { if (!backupBusy) showBackupSheet = false },
                                        onMerge = { performBackupMerge(preview) },
                                        onRequestReplace = { confirmReplace = preview },
                                    )
                                }
                                confirmReplace?.let { target ->
                                    ConfirmDialog(
                                        title = stringResource(R.string.restore_confirm_title),
                                        text = stringResource(R.string.restore_confirm),
                                        confirm = stringResource(R.string.restore_action),
                                        onConfirm = { performBackupReplace(target, skipPreSnapshot = false) },
                                        onDismiss = { confirmReplace = null },
                                        danger = true,
                                    )
                                }
                                snapshotFailedReplace?.let { target ->
                                    ConfirmDialog(
                                        title = stringResource(R.string.restore_pre_snapshot_failed_title),
                                        text = stringResource(R.string.restore_pre_snapshot_failed_desc),
                                        confirm = stringResource(R.string.restore_skip_snapshot_action),
                                        onConfirm = { performBackupReplace(target, skipPreSnapshot = true) },
                                        onDismiss = { snapshotFailedReplace = null },
                                        danger = true,
                                    )
                                }
                                return@Column
                            }
                            if (s.kind == ImportState.Kind.TIMETABLE_JSON && s.sharedTimetable != null) {
                                val now = remember(s) { System.currentTimeMillis() }
                                val newSemId = remember(s) { Ids.next() }
                                val todayMonday = remember { LocalDate.now().with(DayOfWeek.MONDAY) }
                                val defaultSemName = stringResource(R.string.semester_create_default_name)
                                val defaultRefName =
                                    remember(fileName) {
                                        fileName.substringBeforeLast('.').ifBlank { resources.getString(R.string.timetable_badge_reference) }
                                    }
                                val parseBaseSem =
                                    remember(sem, defaultSemName, todayMonday, now) {
                                        sem ?: ImportPlanner.defaultSemester(
                                            name = defaultSemName,
                                            week1Monday = todayMonday,
                                            now = now,
                                        )
                                    }
                                var parseDone by remember(s) { mutableStateOf(false) }
                                var parsedImport by remember(s) { mutableStateOf<SharedTimetableImport?>(null) }
                                var parseWarnings by remember(s) { mutableStateOf<List<String>>(emptyList()) }
                                var parseError by remember(s) { mutableStateOf<String?>(null) }

                                LaunchedEffect(s, parseBaseSem) {
                                    parseDone = false
                                    parseError = null
                                    val res =
                                        withContext(Dispatchers.Default) {
                                            SharedTimetable.toImport(s.sharedTimetable, parseBaseSem, now)
                                        }
                                    val value = res.value
                                    val mappedWarnings =
                                        ImportDiagnosticMapper.mapWarnings(
                                            resources = resources,
                                            warnings = res.warnings,
                                            excludeWeeksExceed = true,
                                        )
                                    if (!res.ok || value == null) {
                                        parsedImport = null
                                        parseWarnings = mappedWarnings
                                        parseError =
                                            ImportDiagnosticMapper
                                                .mapErrors(resources, res.errors)
                                                .joinToString("\n")
                                                .ifBlank { resources.getString(R.string.import_failed) }
                                    } else if (value.courses.isEmpty()) {
                                        parsedImport = null
                                        parseWarnings = mappedWarnings
                                        parseError = resources.getString(R.string.share_import_empty_courses)
                                    } else {
                                        parsedImport = value
                                        parseWarnings = mappedWarnings
                                        referenceName = value.displayName.ifBlank { value.semesterName.ifBlank { defaultRefName } }
                                    }
                                    parseDone = true
                                }

                                val currentParsedImport = parsedImport
                                val timetableParseStage =
                                    when {
                                        !parseDone -> TimetableParseStage.Loading
                                        currentParsedImport == null -> TimetableParseStage.Error(parseError, parseWarnings)
                                        else -> TimetableParseStage.Ready(currentParsedImport, parseWarnings)
                                    }
                                MintContentSwap(
                                    targetState = timetableParseStage,
                                    modifier = Modifier.fillMaxWidth(),
                                    animateSize = true,
                                    label = "import-timetable-parse",
                                    contentKey = { it::class },
                                ) { stage ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        when (stage) {
                                            TimetableParseStage.Loading -> {
                                                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                                                    MintProgressIndicator()
                                                }
                                            }

                                            is TimetableParseStage.Error -> {
                                                MintErrorBanner(
                                                    message = stage.message ?: stringResource(R.string.import_failed),
                                                )
                                                ImportWarningsList(skipped = emptyList(), warnings = stage.warnings)
                                                FilledTonalButton(
                                                    onClick = { picker.launch(pickerMimes) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text(stringResource(R.string.import_pick_again)) }
                                            }

                                            is TimetableParseStage.Ready -> {
                                                val imported = stage.imported
                                                val label = imported.displayName.ifBlank { imported.semesterName.ifBlank { defaultRefName } }
                                                val cardTitle = fileName.ifBlank { label }
                                                TimetableImportPlanSection(
                                                    imported = imported,
                                                    warnings = stage.warnings,
                                                    cardTitle = cardTitle,
                                                    subtitleRes = R.string.import_kind_timetable_json,
                                                    opDescription = resources.getString(R.string.import_op_desc, cardTitle),
                                                    metaSwitchTitleRes = R.string.import_wakeup_apply_meta,
                                                    fallbackReferenceName = label,
                                                    snap = snap,
                                                    activeSemesters = activeSemesters,
                                                    baseSemester = sem,
                                                    targetMode = targetMode,
                                                    onTargetModeChange = { targetMode = it },
                                                    selectedSemesterId = selectedSemesterId,
                                                    onSelectedSemesterIdChange = { selectedSemesterId = it },
                                                    referenceName = referenceName,
                                                    onReferenceNameChange = { referenceName = it },
                                                    replaceImported = replaceImported,
                                                    onReplaceImportedChange = { replaceImported = it },
                                                    newSemId = newSemId,
                                                    todayMonday = todayMonday,
                                                    now = now,
                                                    onPickAgain = { picker.launch(pickerMimes) },
                                                )
                                            }
                                        }
                                    }
                                }
                                return@Column
                            }
                            if (s.kind == ImportState.Kind.SHIFT_CSV || s.kind == ImportState.Kind.SHIFT_XLSX) {
                                if (sem == null) {
                                    EmptyState(
                                        stringResource(R.string.import_no_semester),
                                        icon = Icons.Rounded.UploadFile,
                                        actionLabel = stringResource(R.string.timetable_create_semester),
                                        onAction = { nav.push(Route.EditTimetable()) },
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
                                val currentParsedShift = parsed
                                val shiftParseStage =
                                    when {
                                        !parseDone -> ShiftParseStage.Loading
                                        currentParsedShift == null -> ShiftParseStage.Error
                                        else -> ShiftParseStage.Ready(currentParsedShift)
                                    }
                                MintContentSwap(
                                    targetState = shiftParseStage,
                                    modifier = Modifier.fillMaxWidth(),
                                    animateSize = true,
                                    label = "import-shift-parse",
                                    contentKey = { it::class },
                                ) { stage ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        when (stage) {
                                            ShiftParseStage.Loading -> {
                                                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                                                    MintProgressIndicator()
                                                }
                                            }

                                            ShiftParseStage.Error -> {
                                                MintErrorBanner(message = stringResource(R.string.shift_parse_failed))
                                                FilledTonalButton(
                                                    onClick = { picker.launch(pickerMimes) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text(stringResource(R.string.import_pick_again)) }
                                            }

                                            is ShiftParseStage.Ready -> {
                                                val schedule = stage.schedule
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
                                                FilledTonalButton(
                                                    onClick = { picker.launch(pickerMimes) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { Text(stringResource(R.string.import_pick_again)) }
                                            }
                                        }
                                    }
                                }
                                return@Column
                            }
                            var committed by remember(s) { mutableStateOf(false) }
                            val now = remember(s) { System.currentTimeMillis() }
                            var wakeUpParsed by remember(s) { mutableStateOf<WakeUpImport?>(null) }
                            var applyWakeUpMeta by remember(s) { mutableStateOf(false) }
                            val newSemId = remember(s) { Ids.next() }
                            val defaultRefName =
                                remember(fileName) {
                                    fileName.substringBeforeLast('.').ifBlank { resources.getString(R.string.timetable_badge_reference) }
                                }
                            LaunchedEffect(fileName) {
                                if (referenceName.isBlank()) referenceName = defaultRefName
                            }
                            var icsParseState by remember(s) { mutableStateOf<ImportResult<IcsCalendar>?>(null) }
                            LaunchedEffect(s) {
                                icsParseState =
                                    if (s.kind == ImportState.Kind.ICS) {
                                        withContext(Dispatchers.Default) {
                                            IcsParser.parse(s.text.orEmpty())
                                        }
                                    } else {
                                        null
                                    }
                            }
                            val icsParseResult: ImportResult<IcsCalendar>? = icsParseState
                            val cal: IcsCalendar? = icsParseResult?.value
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
                            val isTimetableImport =
                                s.kind == ImportState.Kind.XLSX ||
                                    s.kind == ImportState.Kind.WAKEUP ||
                                    s.kind == ImportState.Kind.COURSE_CSV ||
                                    s.kind == ImportState.Kind.EAS_HTML ||
                                    mode == IcsMode.COURSES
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
                            val desc = stringResource(R.string.import_op_desc, fileName)
                            // 计算变更集（预览与最终应用用同一个）；XLSX/WakeUp/ICS 解析放在后台，避免大文件卡主线程
                            var plan by remember(s) { mutableStateOf<PlanResult?>(null) }
                            LaunchedEffect(s, icsParseResult, mode, usedSem, snap, desc, effectiveReplaceImported) {
                                if (s.kind == ImportState.Kind.ICS && icsParseResult == null) {
                                    plan = null
                                    return@LaunchedEffect
                                }
                                plan =
                                    withContext(Dispatchers.Default) {
                                        runCatching {
                                            when {
                                                s.kind == ImportState.Kind.COURSE_CSV -> {
                                                    val r = CourseCsvImporter.import(s.text.orEmpty(), usedSem, now)
                                                    PlanResult(
                                                        r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                        ImportDiagnosticMapper.mapWarnings(resources, r.warnings, excludeWeeksExceed = true),
                                                        ImportDiagnosticMapper.mapErrors(resources, r.errors),
                                                        r.value?.skipped.orEmpty(),
                                                        r.value?.maxWeek ?: 0,
                                                        r.value?.courses?.size ?: 0,
                                                    )
                                                }

                                                s.kind == ImportState.Kind.EAS_HTML -> {
                                                    val r =
                                                        if (s.bytes != null) {
                                                            EasHtmlTimetableImporter.import(s.bytes, usedSem, now)
                                                        } else {
                                                            EasHtmlTimetableImporter.importHtml(s.text.orEmpty(), usedSem, now)
                                                        }
                                                    PlanResult(
                                                        r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                        ImportDiagnosticMapper.mapWarnings(resources, r.warnings, excludeWeeksExceed = true),
                                                        ImportDiagnosticMapper.mapErrors(resources, r.errors),
                                                        r.value?.skipped.orEmpty(),
                                                        r.value?.maxWeek ?: 0,
                                                        r.value?.courses?.size ?: 0,
                                                    )
                                                }

                                                s.kind == ImportState.Kind.XLSX -> {
                                                    val r = XlsxTimetableImporter.import(s.bytes ?: ByteArray(0), usedSem, now)
                                                    PlanResult(
                                                        r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                        ImportDiagnosticMapper.mapWarnings(resources, r.warnings, excludeWeeksExceed = true),
                                                        ImportDiagnosticMapper.mapErrors(resources, r.errors),
                                                        r.value?.skipped.orEmpty(),
                                                        r.value?.maxWeek ?: 0,
                                                    )
                                                }

                                                s.kind == ImportState.Kind.WAKEUP -> {
                                                    val r = WakeUpImporter.import(s.text.orEmpty(), usedSem, now)
                                                    wakeUpParsed = r.value
                                                    PlanResult(
                                                        r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                        ImportDiagnosticMapper.mapWarnings(resources, r.warnings, excludeWeeksExceed = true),
                                                        ImportDiagnosticMapper.mapErrors(resources, r.errors),
                                                        r.value?.skipped.orEmpty(),
                                                        r.value?.maxWeek ?: 0,
                                                    )
                                                }

                                                cal == null -> {
                                                    val icsErrors =
                                                        ImportDiagnosticMapper
                                                            .mapErrors(resources, icsParseResult?.errors.orEmpty())
                                                            .ifEmpty { listOf(resources.getString(R.string.import_parse_ics_failed)) }
                                                    PlanResult(
                                                        null,
                                                        ImportDiagnosticMapper.mapWarnings(resources, icsParseResult?.warnings.orEmpty(), excludeWeeksExceed = true),
                                                        icsErrors,
                                                        emptyList(),
                                                        0,
                                                    )
                                                }

                                                mode == IcsMode.COURSES -> {
                                                    val r = IcsImporter.toCourses(cal, usedSem, now)
                                                    PlanResult(
                                                        r.value?.let { ImportPlanner.planCourses(snap, usedSem, it.courses, now, desc, replaceImported = effectiveReplaceImported) },
                                                        ImportDiagnosticMapper.mapWarnings(
                                                            resources,
                                                            icsParseResult.warnings + r.warnings,
                                                            excludeWeeksExceed = true,
                                                        ),
                                                        ImportDiagnosticMapper.mapErrors(resources, r.errors),
                                                        r.value?.skipped.orEmpty(),
                                                        r.value?.maxWeek ?: 0,
                                                    )
                                                }

                                                else -> {
                                                    val ev = IcsImporter.toEvents(cal, now)
                                                    val tk = IcsImporter.toTasks(cal, now)
                                                    // 日程并进待办：导入的日历事件也落成待办
                                                    val recs = ev.value.orEmpty().map { Unify.eventToTask(it, it.id, 0) } + tk.value.orEmpty()
                                                    PlanResult(
                                                        ImportPlanner.planAdds(recs, now, desc),
                                                        ImportDiagnosticMapper.mapWarnings(
                                                            resources,
                                                            icsParseResult.warnings + ev.warnings + tk.warnings,
                                                            excludeWeeksExceed = true,
                                                        ),
                                                        ImportDiagnosticMapper.mapErrors(resources, ev.errors + tk.errors),
                                                        emptyList(),
                                                        0,
                                                    )
                                                }
                                            }
                                        }.getOrElse { err ->
                                            PlanResult(
                                                null,
                                                emptyList(),
                                                listOf(ErrorMessageMapper.mapMessage(ctx, err, R.string.import_failed)),
                                                emptyList(),
                                                0,
                                            )
                                        }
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
                                        ImportState.Kind.COURSE_CSV -> R.string.import_kind_csv
                                        ImportState.Kind.EAS_HTML -> R.string.import_kind_html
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
                                } else if ((s.kind == ImportState.Kind.COURSE_CSV || s.kind == ImportState.Kind.EAS_HTML) && (plan?.courseCount ?: 0) > 0) {
                                    Text(
                                        stringResource(R.string.import_wakeup_summary, plan?.courseCount ?: 0, plan?.maxWeek ?: 0),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (s.kind == ImportState.Kind.WAKEUP && effectiveMode != ImportTargetMode.AUTO_PRIMARY) {
                                val wu = wakeUpParsed
                                val compareSem = if (effectiveMode == ImportTargetMode.EXISTING_SEMESTER) selectedExistingSem else sem
                                if (wu != null) {
                                    SemesterMetadataSwitchRow(
                                        suggestedWeek1Monday = wu.suggestedWeek1Monday,
                                        suggestedTotalWeeks = wu.suggestedTotalWeeks,
                                        suggestedPeriodCount = wu.suggestedPeriods.size,
                                        compareSemester = compareSem,
                                        titleRes = R.string.import_wakeup_apply_meta,
                                        checked = applyWakeUpMeta,
                                        onCheckedChange = { applyWakeUpMeta = it },
                                    )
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
                                    SwitchRow(
                                        title = stringResource(R.string.import_use_week1, ctx.fullDate(suggested)),
                                        subtitle = stringResource(R.string.import_current_week1, ctx.fullDate(selectedExistingSem.week1Monday)),
                                        checked = useSuggestedWeek1,
                                        onChange = { useSuggestedWeek1 = it },
                                    )
                                }
                            }
                            val planBodyStage =
                                plan?.let { ImportPlanBodyStage.Ready(plan = it, finalCs = finalCs) }
                                    ?: ImportPlanBodyStage.Loading
                            MintContentSwap(
                                targetState = planBodyStage,
                                modifier = Modifier.fillMaxWidth(),
                                animateSize = true,
                                label = "import-plan-body",
                                contentKey = { it::class },
                            ) { stage ->
                                when (stage) {
                                    ImportPlanBodyStage.Loading -> {
                                        MintLinearProgressIndicator(Modifier.fillMaxWidth())
                                    }

                                    is ImportPlanBodyStage.Ready -> {
                                        val activePlan = stage.plan
                                        Column(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            AnimatedErrorBanner(
                                                error = activePlan.errors.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                                                label = "import-plan-errors",
                                            ) { errMsg ->
                                                MintErrorBanner(message = errMsg)
                                            }
                                            if (activePlan.maxWeek > effectiveSem.totalWeeks) Text(stringResource(R.string.import_weeks_exceed, activePlan.maxWeek, effectiveSem.totalWeeks), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                            ImportWarningsList(skipped = activePlan.skipped, warnings = activePlan.warnings)

                                            val cs = stage.finalCs
                                            val isRefDestination = effectiveMode == ImportTargetMode.NEW_REFERENCE
                                            if (cs != null) {
                                                val targetTab = if (isTimetableImport) Tab.TIMETABLE else Tab.CALENDAR
                                                val targetSemesterId =
                                                    if (isTimetableImport) {
                                                        resolveImportTargetSemesterId(
                                                            mode = effectiveMode,
                                                            selectedExistingSemesterId = selectedExistingSem?.id,
                                                            newSemesterId = newSemId,
                                                        )
                                                    } else {
                                                        null
                                                    }
                                                ImportCommitActions(
                                                    cs = cs,
                                                    snap = snap,
                                                    committed = committed,
                                                    onCommitted = { committed = true },
                                                    canPreview = isTimetableImport && !isRefDestination,
                                                    isRefDestination = isRefDestination,
                                                    isTimetableImport = isTimetableImport,
                                                    targetTab = targetTab,
                                                    targetSemesterId = targetSemesterId,
                                                    showChangeList = !isTimetableImport || isRefDestination,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            FilledTonalButton(
                                enabled = !committed,
                                onClick = { picker.launch(pickerMimes) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.import_pick_again)) }
                        }
                    }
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
    val courseCount: Int = 0,
)

@Composable
internal fun ImportHubCards(
    exportingTemplate: Boolean,
    onPickFile: () -> Unit,
    onOpenShareImport: () -> Unit,
    onDownloadTemplate: () -> Unit,
) {
    MintCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.timetable_import_file),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.import_pick_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onPickFile,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.import_pick))
            }
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(
                onClick = onOpenShareImport,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.share_import_title))
            }
        }
    }

    MintCard {
        Text(
            text = stringResource(R.string.import_csv_template_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.import_csv_template_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.import_csv_template_columns),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        FilledTonalButton(
            onClick = onDownloadTemplate,
            enabled = !exportingTemplate,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.import_csv_template_download))
        }
    }

    MintCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.import_html_recovery_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.import_html_recovery_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal enum class ShareImportLoadingPhase {
    FETCHING,
    DECODING_IMAGE,
}

internal sealed interface ShareImportUiState {
    data object Idle : ShareImportUiState

    data class Loading(
        val phase: ShareImportLoadingPhase = ShareImportLoadingPhase.FETCHING,
    ) : ShareImportUiState

    data class Ready(
        val payload: SharedTimetablePayload,
        val imported: SharedTimetableImport,
        val warnings: List<String> = emptyList(),
    ) : ShareImportUiState

    data class Error(
        val message: String,
        val warnings: List<String> = emptyList(),
    ) : ShareImportUiState
}

/** 从同学分享的工课链接、分享码或 `goke://share` 深链拉取课表，预览后按标准 ChangeSet 导入。 */
@Composable
fun ImportShareScreen(
    initialInput: String?,
    onBack: () -> Unit,
    targetSemesterId: String? = null,
) {
    ImportShareScreenContent(
        initialInput = initialInput,
        onBack = onBack,
        targetSemesterId = targetSemesterId,
    )
}

@Composable
internal fun ImportShareScreenContent(
    initialInput: String?,
    onBack: () -> Unit,
    targetSemesterId: String? = null,
    initialUiState: ShareImportUiState = ShareImportUiState.Idle,
    readClipboard: (Context) -> ClipboardReadResult = { readClipboardTextSafely(it, trim = true) },
    decodeQrUri: (Context, Uri) -> String? = { ctx, uri -> ShareQrDecoder.decodeUri(ctx, uri) },
    fetchPayload: suspend (serverUrl: String, code: String) -> SharedTimetablePayload = { server, code ->
        TimetableShareClient(server).getShare(code)
    },
    scannerContent: @Composable (
        onScanned: (String) -> Unit,
        onError: (String) -> Unit,
        onDismiss: () -> Unit,
    ) -> Unit = { onScanned, onError, onDismiss ->
        ShareQrScannerDialog(
            onScanned = onScanned,
            onError = onError,
            onDismiss = onDismiss,
        )
    },
) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val app = LocalApp.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val snap = liveSnapshot()
    val shareState by app.timetableShare.state.collectAsStateWithLifecycle()
    val activeSemesters =
        remember(snap.semesters) {
            snap.semesters
                .filter { it.deletedAt == null }
                .sortedWith(compareByDescending<Semester> { it.isCurrent }.thenBy { it.isReference }.thenByDescending { it.week1Monday })
        }
    val sem =
        targetSemesterId?.let { id -> activeSemesters.firstOrNull { it.id == id } }
            ?: snap.currentSemester

    var input by remember { mutableStateOf(initialInput.orEmpty()) }
    var uiState by remember { mutableStateOf(initialUiState) }
    var showScanner by remember { mutableStateOf(false) }
    var targetMode by remember {
        mutableStateOf(
            ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = true, targetSemesterId = targetSemesterId),
        )
    }
    var selectedSemesterId by remember {
        mutableStateOf<String?>(
            activeSemesters.firstOrNull { it.id == targetSemesterId }?.id
                ?: sem?.id
                ?: activeSemesters.firstOrNull()?.id,
        )
    }
    var replaceImported by remember { mutableStateOf(false) }
    var referenceName by remember { mutableStateOf("") }
    var newSemId by remember { mutableStateOf(Ids.next()) }
    val todayMonday = remember { LocalDate.now().with(DayOfWeek.MONDAY) }

    LaunchedEffect(activeSemesters, targetSemesterId) {
        if (activeSemesters.isEmpty()) {
            if (targetMode == ImportTargetMode.EXISTING_SEMESTER) {
                targetMode = ImportTargetMode.AUTO_PRIMARY
            }
            selectedSemesterId = null
        } else {
            if (targetMode == ImportTargetMode.AUTO_PRIMARY) {
                targetMode = ImportPlanner.defaultTargetMode(activeSemesters, isShareImport = true, targetSemesterId = targetSemesterId)
            }
            if (selectedSemesterId == null || activeSemesters.none { it.id == selectedSemesterId }) {
                selectedSemesterId =
                    activeSemesters.firstOrNull { it.id == targetSemesterId }?.id
                        ?: sem?.id
                        ?: activeSemesters.first().id
            }
        }
    }

    var cameraPermanentlyDenied by remember { mutableStateOf(false) }

    fun fetch(raw: String) {
        if ((uiState as? ShareImportUiState.Loading)?.phase == ShareImportLoadingPhase.FETCHING) return
        cameraPermanentlyDenied = false
        val parsedRef = TimetableShareClient.parseShareInput(raw)
        if (parsedRef == null) {
            uiState = ShareImportUiState.Error(resources.getString(R.string.share_import_invalid_input))
            return
        }
        val targetServer =
            TimetableShareClient.resolveAllowedServer(
                parsedServerUrl = parsedRef.serverUrl,
                configuredServerUrl = shareState.serverUrl,
                defaultServerUrl = shareState.defaultServerUrl.ifBlank { TimetableShareManager.DEFAULT_SERVER_URL },
            )
        if (targetServer == null) {
            uiState = ShareImportUiState.Error(resources.getString(R.string.share_import_untrusted_server))
            return
        }
        uiState = ShareImportUiState.Loading(ShareImportLoadingPhase.FETCHING)
        val parseBaseSem =
            sem ?: ImportPlanner.defaultSemester(
                name = resources.getString(R.string.semester_create_default_name),
                week1Monday = todayMonday,
                now = System.currentTimeMillis(),
            )
        scope.launch {
            try {
                val payload = fetchPayload(targetServer, parsedRef.code)
                val now = System.currentTimeMillis()
                val res = withContext(Dispatchers.Default) { SharedTimetable.toImport(payload, parseBaseSem, now) }
                val value = res.value
                val mappedWarnings =
                    ImportDiagnosticMapper.mapWarnings(
                        resources = resources,
                        warnings = res.warnings,
                        excludeWeeksExceed = true,
                    )
                if (!res.ok || value == null) {
                    val message =
                        ImportDiagnosticMapper
                            .mapErrors(resources, res.errors)
                            .joinToString("\n")
                            .ifBlank { resources.getString(R.string.import_failed) }
                    uiState = ShareImportUiState.Error(message = message, warnings = mappedWarnings)
                } else if (value.courses.isEmpty()) {
                    uiState =
                        ShareImportUiState.Error(
                            message = resources.getString(R.string.share_import_empty_courses),
                            warnings = mappedWarnings,
                        )
                } else {
                    newSemId = Ids.next()
                    targetMode =
                        ImportPlanner.defaultTargetMode(
                            activeSemesters,
                            isShareImport = true,
                            targetSemesterId = targetSemesterId,
                        )
                    selectedSemesterId =
                        activeSemesters.firstOrNull { it.id == targetSemesterId }?.id
                            ?: sem?.id
                            ?: activeSemesters.firstOrNull()?.id
                    referenceName =
                        value.displayName.ifBlank {
                            value.semesterName.ifBlank { resources.getString(R.string.share_import_default_name) }
                        }
                    uiState =
                        ShareImportUiState.Ready(
                            payload = payload,
                            imported = value,
                            warnings = mappedWarnings,
                        )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ShareException) {
                val message =
                    if (e.status == 404 || e.status == 410) {
                        resources.getString(R.string.share_import_expired_or_not_found)
                    } else {
                        ErrorMessageMapper.mapMessage(ctx, e, R.string.import_failed)
                    }
                uiState = ShareImportUiState.Error(message)
            } catch (e: Throwable) {
                uiState = ShareImportUiState.Error(ErrorMessageMapper.mapMessage(ctx, e, R.string.import_failed))
            }
        }
    }

    LaunchedEffect(initialInput) {
        if (!initialInput.isNullOrBlank() && uiState is ShareImportUiState.Idle) {
            fetch(initialInput)
        }
    }

    val requestCameraPermission =
        rememberRuntimePermissionRequester(Manifest.permission.CAMERA) { granted, permanentlyDenied ->
            if (granted) {
                if (uiState is ShareImportUiState.Error) {
                    uiState = ShareImportUiState.Idle
                }
                showScanner = true
            } else {
                cameraPermanentlyDenied = permanentlyDenied
                uiState = ShareImportUiState.Error(resources.getString(R.string.share_import_camera_denied))
                if (permanentlyDenied) {
                    openAppDetailsSettings(ctx)
                }
            }
        }

    val galleryPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null || uiState is ShareImportUiState.Loading) return@rememberLauncherForActivityResult
            cameraPermanentlyDenied = false
            uiState = ShareImportUiState.Loading(ShareImportLoadingPhase.DECODING_IMAGE)
            scope.launch {
                val decoded = withContext(Dispatchers.Default) { decodeQrUri(ctx, uri) }
                if (decoded.isNullOrBlank()) {
                    uiState = ShareImportUiState.Error(resources.getString(R.string.share_import_qr_not_found))
                } else {
                    input = decoded
                    fetch(decoded)
                }
            }
        }

    val busy = uiState is ShareImportUiState.Loading
    val isFetching = (uiState as? ShareImportUiState.Loading)?.phase == ShareImportLoadingPhase.FETCHING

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
                    onImeAction = { if (!busy && input.isNotBlank()) fetch(input) },
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                if (uiState is ShareImportUiState.Error) {
                                    uiState = ShareImportUiState.Idle
                                }
                                cameraPermanentlyDenied = false
                                showScanner = true
                            } else {
                                requestCameraPermission()
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.share_import_scan),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            galleryPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.share_import_gallery),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            when (val result = readClipboard(ctx)) {
                                is ClipboardReadResult.Text -> {
                                    input = result.value
                                }

                                ClipboardReadResult.Empty -> {
                                    actions.toast(resources.getString(R.string.share_import_clipboard_empty))
                                }

                                ClipboardReadResult.Unavailable -> {
                                    actions.toast(resources.getString(R.string.share_import_clipboard_unavailable))
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.share_import_paste),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { fetch(input) },
                    enabled = !busy && input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    MintContentSwap(
                        targetState = isFetching,
                        contentAlignment = Alignment.Center,
                        label = "share-import-fetch-label",
                    ) { loadingState ->
                        Text(stringResource(if (loadingState) R.string.share_import_fetching else R.string.share_import_fetch))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.share_import_server_hint, shareState.effectiveServerUrl.ifBlank { TimetableShareManager.DEFAULT_SERVER_URL }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(
                visible = busy,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                MintLinearProgressIndicator(Modifier.fillMaxWidth())
            }

            val errorState = uiState as? ShareImportUiState.Error
            var lastErrorState by remember { mutableStateOf<ShareImportUiState.Error?>(null) }
            if (errorState != null) {
                lastErrorState = errorState
            }
            AnimatedVisibility(
                visible = errorState != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
            ) {
                val displayError = lastErrorState ?: return@AnimatedVisibility
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MintErrorBanner(
                        message = displayError.message,
                        primaryActionLabel = if (cameraPermanentlyDenied) stringResource(R.string.error_banner_open_settings) else null,
                        onPrimaryAction =
                            if (cameraPermanentlyDenied) {
                                { openAppDetailsSettings(ctx) }
                            } else {
                                null
                            },
                    )
                    if (displayError.warnings.isNotEmpty()) {
                        ImportWarningsList(skipped = emptyList(), warnings = displayError.warnings)
                    }
                }
            }

            val readyState = uiState as? ShareImportUiState.Ready
            var lastReadyState by remember { mutableStateOf<ShareImportUiState.Ready?>(null) }
            if (readyState != null) {
                lastReadyState = readyState
            }
            AnimatedVisibility(
                visible = readyState != null,
                enter = expandVertically(MintTheme.spec()) + fadeIn(MintTheme.effects()),
                exit = shrinkVertically(MintTheme.spec()) + fadeOut(MintTheme.fastEffects()),
                label = "share-import-ready",
            ) {
                val activeReady = lastReadyState ?: return@AnimatedVisibility
                val imported = activeReady.imported
                val now = remember(imported) { System.currentTimeMillis() }
                val label = imported.displayName.ifBlank { imported.semesterName.ifBlank { resources.getString(R.string.share_import_default_name) } }
                TimetableImportPlanSection(
                    imported = imported,
                    warnings = activeReady.warnings,
                    cardTitle = label,
                    subtitleRes = null,
                    opDescription = resources.getString(R.string.share_import_op_desc, label),
                    metaSwitchTitleRes = R.string.share_import_apply_semester,
                    fallbackReferenceName = label,
                    snap = snap,
                    activeSemesters = activeSemesters,
                    baseSemester = sem,
                    targetMode = targetMode,
                    onTargetModeChange = { targetMode = it },
                    selectedSemesterId = selectedSemesterId,
                    onSelectedSemesterIdChange = { selectedSemesterId = it },
                    referenceName = referenceName,
                    onReferenceNameChange = { referenceName = it },
                    replaceImported = replaceImported,
                    onReplaceImportedChange = { replaceImported = it },
                    newSemId = newSemId,
                    todayMonday = todayMonday,
                    now = now,
                )
            }
        }
    }

    if (showScanner) {
        scannerContent(
            { decoded ->
                showScanner = false
                input = decoded
                fetch(decoded)
            },
            { msg ->
                showScanner = false
                uiState = ShareImportUiState.Error(msg)
            },
            { showScanner = false },
        )
    }
}

@Composable
private fun TimetableImportPlanSection(
    imported: SharedTimetableImport,
    warnings: List<String>,
    cardTitle: String,
    subtitleRes: Int?,
    opDescription: String,
    metaSwitchTitleRes: Int,
    fallbackReferenceName: String,
    snap: Snapshot,
    activeSemesters: List<Semester>,
    baseSemester: Semester?,
    targetMode: ImportTargetMode,
    onTargetModeChange: (ImportTargetMode) -> Unit,
    selectedSemesterId: String?,
    onSelectedSemesterIdChange: (String) -> Unit,
    referenceName: String,
    onReferenceNameChange: (String) -> Unit,
    replaceImported: Boolean,
    onReplaceImportedChange: (Boolean) -> Unit,
    newSemId: String,
    todayMonday: LocalDate,
    now: Long,
    onPickAgain: (() -> Unit)? = null,
) {
    val defaultSemName = stringResource(R.string.semester_create_default_name)
    var committed by remember(imported) { mutableStateOf(false) }
    var applySemesterMeta by remember(imported) { mutableStateOf(false) }

    val selectedExistingSem: Semester? =
        activeSemesters.firstOrNull { it.id == selectedSemesterId } ?: baseSemester ?: activeSemesters.firstOrNull()
    val effectiveMode: ImportTargetMode =
        if (activeSemesters.isEmpty() && targetMode == ImportTargetMode.EXISTING_SEMESTER) {
            ImportTargetMode.AUTO_PRIMARY
        } else {
            targetMode
        }
    val autoPrimaryName = imported.semesterName.ifBlank { defaultSemName }
    val effectiveRefName = referenceName.trim().ifBlank { fallbackReferenceName }
    val cs =
        remember(
            snap,
            effectiveMode,
            selectedExistingSem,
            baseSemester,
            imported,
            applySemesterMeta,
            replaceImported,
            effectiveRefName,
            autoPrimaryName,
            newSemId,
            opDescription,
        ) {
            SharedTimetable.planImportForDestination(
                snapshot = snap,
                mode = effectiveMode,
                existingSemester = selectedExistingSem,
                baseFallbackSemester = baseSemester ?: selectedExistingSem,
                imported = imported,
                now = now,
                description = opDescription,
                newSemesterId = newSemId,
                referenceName = effectiveRefName,
                autoPrimaryName = autoPrimaryName,
                fallbackWeek1Monday = todayMonday,
                applySemesterMetadata = applySemesterMeta,
                replaceImported = replaceImported,
            )
        }

    MintCard {
        Text(cardTitle, style = MaterialTheme.typography.titleMedium)
        if (subtitleRes != null) {
            Text(
                stringResource(subtitleRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
        onModeChange = onTargetModeChange,
        selectedSemesterId = selectedExistingSem?.id,
        onSelectedSemesterIdChange = onSelectedSemesterIdChange,
        referenceName = referenceName,
        onReferenceNameChange = onReferenceNameChange,
        replaceImported = replaceImported,
        onReplaceImportedChange = onReplaceImportedChange,
        autoPrimaryName = autoPrimaryName,
        autoPrimaryWeek1 = imported.suggestedWeek1Monday ?: todayMonday,
    )

    if (effectiveMode == ImportTargetMode.EXISTING_SEMESTER && selectedExistingSem != null) {
        SemesterMetadataSwitchRow(
            suggestedWeek1Monday = imported.suggestedWeek1Monday,
            suggestedTotalWeeks = imported.suggestedTotalWeeks,
            suggestedPeriodCount = imported.suggestedPeriods.size,
            compareSemester = selectedExistingSem,
            titleRes = metaSwitchTitleRes,
            checked = applySemesterMeta,
            onCheckedChange = { applySemesterMeta = it },
        )
    }

    ImportWarningsList(skipped = imported.skipped, warnings = warnings)

    val targetSemesterId =
        resolveImportTargetSemesterId(
            mode = effectiveMode,
            selectedExistingSemesterId = selectedExistingSem?.id,
            newSemesterId = newSemId,
        )
    val isRefDestination = effectiveMode == ImportTargetMode.NEW_REFERENCE
    ImportCommitActions(
        cs = cs,
        snap = snap,
        committed = committed,
        onCommitted = { committed = true },
        canPreview = !isRefDestination,
        isRefDestination = isRefDestination,
        isTimetableImport = true,
        targetTab = Tab.TIMETABLE,
        targetSemesterId = targetSemesterId,
        onPickAgain = onPickAgain,
    )
}

@Composable
private fun SemesterMetadataSwitchRow(
    suggestedWeek1Monday: LocalDate?,
    suggestedTotalWeeks: Int?,
    suggestedPeriodCount: Int,
    compareSemester: Semester?,
    titleRes: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val hasMeta =
        (suggestedWeek1Monday != null && suggestedWeek1Monday != compareSemester?.week1Monday) ||
            (suggestedTotalWeeks != null && suggestedTotalWeeks != compareSemester?.totalWeeks) ||
            suggestedPeriodCount > 0
    if (!hasMeta) return
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val parts =
        buildList {
            suggestedWeek1Monday?.let { add(resources.getString(R.string.import_meta_week1, ctx.fullDate(it))) }
            suggestedTotalWeeks?.let { add(resources.getString(R.string.import_meta_weeks, it)) }
            if (suggestedPeriodCount > 0) add(resources.getString(R.string.import_meta_periods, suggestedPeriodCount))
        }
    SwitchRow(
        title = stringResource(titleRes),
        subtitle =
            if (parts.isNotEmpty()) {
                stringResource(R.string.import_wakeup_meta_detail, parts.joinToString(" · "))
            } else {
                null
            },
        checked = checked,
        onChange = onCheckedChange,
    )
}

internal const val IMPORT_WARNINGS_COLLAPSED_LIMIT = 5

@Composable
internal fun ImportWarningsList(
    skipped: List<String>,
    warnings: List<String>,
) {
    if (skipped.isEmpty() && warnings.isEmpty()) return
    var expanded by remember(warnings) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().animateContentSize(MintTheme.spec()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (skipped.isNotEmpty()) {
            Text(
                stringResource(R.string.import_skipped, skipped.size, skipped.take(3).joinToString("、")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (warnings.isNotEmpty()) {
            Text(
                text = stringResource(R.string.import_warnings_header, warnings.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val visibleWarnings = if (expanded) warnings else warnings.take(IMPORT_WARNINGS_COLLAPSED_LIMIT)
            visibleWarnings.forEach { w ->
                Text("· $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (warnings.size > IMPORT_WARNINGS_COLLAPSED_LIMIT) {
                val remaining = warnings.size - IMPORT_WARNINGS_COLLAPSED_LIMIT
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) {
                    Text(
                        if (expanded) {
                            stringResource(R.string.import_warnings_collapse)
                        } else {
                            stringResource(R.string.import_warnings_expand, remaining)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportCommitActions(
    cs: ChangeSet,
    snap: Snapshot,
    committed: Boolean,
    onCommitted: () -> Unit,
    canPreview: Boolean,
    isRefDestination: Boolean,
    isTimetableImport: Boolean,
    targetTab: Tab,
    targetSemesterId: String?,
    showChangeList: Boolean = false,
    onPickAgain: (() -> Unit)? = null,
) {
    val resources = LocalResources.current
    val app = LocalApp.current
    val nav = LocalNav.current
    val actions = LocalActions.current

    ImportActionFooter(
        cs = cs,
        committed = committed,
        canPreview = canPreview,
        applyLabelRes = if (isRefDestination && isTimetableImport) R.string.import_reference_apply else R.string.apply_changes,
        onPreview = {
            app.advanced.stagePreview(cs, showOnTimetable = true)
            finishImportNavigation(nav, Tab.TIMETABLE, targetSemesterId)
        },
        onApply = {
            if (committed) return@ImportActionFooter
            onCommitted()
            actions.feedback(FeedbackEvent.SUCCESS)
            actions.commit(cs, resources.getString(R.string.imported_toast))
            finishImportNavigation(nav, targetTab, targetSemesterId)
        },
        previewContent =
            if (showChangeList) {
                {
                    ChangeList(cs, snap)
                    Spacer(Modifier.height(4.dp))
                }
            } else {
                null
            },
    )

    if (onPickAgain != null) {
        FilledTonalButton(
            enabled = !committed,
            onClick = onPickAgain,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.import_pick_again)) }
    }
}

/** 根据导入目标模式解析导入完成后应切到的学期 ID。 */
internal fun resolveImportTargetSemesterId(
    mode: ImportTargetMode,
    selectedExistingSemesterId: String?,
    newSemesterId: String,
): String? =
    when (mode) {
        ImportTargetMode.EXISTING_SEMESTER -> selectedExistingSemesterId
        ImportTargetMode.NEW_REFERENCE, ImportTargetMode.AUTO_PRIMARY -> newSemesterId
    }

/** 统一导入完成后的根页跳转：切课表 Tab 时一并写入待切换学期 ID，切日历等其他 Tab 不动 pendingSemesterId。 */
internal fun finishImportNavigation(
    nav: Nav,
    targetTab: Tab,
    targetSemesterId: String? = null,
) {
    if (targetTab == Tab.TIMETABLE && targetSemesterId != null) {
        nav.pendingSemesterId = targetSemesterId
    }
    nav.tab = targetTab
    nav.clearToRoot()
}

@Composable
internal fun ImportActionFooter(
    cs: ChangeSet,
    committed: Boolean,
    canPreview: Boolean,
    applyLabelRes: Int,
    onPreview: (() -> Unit)? = null,
    onApply: () -> Unit,
    previewContent: (@Composable () -> Unit)? = null,
) {
    if (cs.isEmpty) {
        Text(stringResource(R.string.import_nothing_new), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Text(
        stringResource(R.string.changes_breakdown, cs.addCount, cs.modifyCount, cs.removeCount),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    previewContent?.invoke()
    if (canPreview && onPreview != null) {
        Button(
            enabled = !committed,
            onClick = onPreview,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.shift_preview_on_timetable)) }
        FilledTonalButton(
            enabled = !committed,
            onClick = {
                if (committed) return@FilledTonalButton
                onApply()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(applyLabelRes)) }
    } else {
        Button(
            enabled = !committed,
            onClick = {
                if (committed) return@Button
                onApply()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(applyLabelRes)) }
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
    val resources = LocalResources.current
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
                                        semester.isReference -> resources.getString(R.string.import_destination_semester_ref_tag, semester.name)
                                        semester.isCurrent -> resources.getString(R.string.import_destination_semester_current_tag, semester.name)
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

private sealed interface TimetableParseStage {
    data object Loading : TimetableParseStage

    data class Error(
        val message: String?,
        val warnings: List<String>,
    ) : TimetableParseStage

    data class Ready(
        val imported: SharedTimetableImport,
        val warnings: List<String>,
    ) : TimetableParseStage
}

private sealed interface ShiftParseStage {
    data object Loading : ShiftParseStage

    data object Error : ShiftParseStage

    data class Ready(
        val schedule: ParsedShiftSchedule,
    ) : ShiftParseStage
}

private sealed interface ImportPlanBodyStage {
    data object Loading : ImportPlanBodyStage

    data class Ready(
        val plan: PlanResult,
        val finalCs: ChangeSet?,
    ) : ImportPlanBodyStage
}
