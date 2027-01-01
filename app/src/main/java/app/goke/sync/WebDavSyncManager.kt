package app.goke.sync

import android.content.Context
import app.goke.R
import app.goke.core.model.AttachmentRefs
import app.goke.core.model.Snapshot
import app.goke.core.model.isSafeAttachmentFileName
import app.goke.core.sync.AttachmentSyncSummary
import app.goke.core.sync.LocalAttachmentInput
import app.goke.core.sync.RemoteBackupInfo
import app.goke.core.sync.SyncCrypto
import app.goke.core.sync.SyncCryptoErrorCode
import app.goke.core.sync.SyncCryptoException
import app.goke.core.sync.WebDavClient
import app.goke.core.sync.WebDavConfig
import app.goke.core.sync.WebDavErrorCode
import app.goke.core.sync.WebDavException
import app.goke.core.sync.WebDavSyncOutcome
import app.goke.core.util.MintJson
import app.goke.data.Attachments
import app.goke.data.AutoBackup
import app.goke.data.Repository
import app.goke.data.Telemetry
import app.goke.data.WebDavCredentialVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

sealed interface AttachmentDownloadResult {
    data object Success : AttachmentDownloadResult

    data object NotConfigured : AttachmentDownloadResult

    data object MissingPassphrase : AttachmentDownloadResult

    data object NotFound : AttachmentDownloadResult

    data class Error(
        val message: String,
    ) : AttachmentDownloadResult
}

sealed interface RemoteBackupsState {
    data object Idle : RemoteBackupsState

    data object Loading : RemoteBackupsState

    data class Loaded(
        val backups: List<RemoteBackupInfo>,
    ) : RemoteBackupsState

    data class Error(
        val message: String,
    ) : RemoteBackupsState
}

data class BackupRestoreError(
    val fileName: String,
    val message: String,
)

data class WebDavSyncState(
    val prefs: WebDavPrefs = WebDavPrefs(),
    val syncing: Boolean = false,
    val testing: Boolean = false,
    val connectionVerified: Boolean = false,
    val lastError: String? = null,
    val backupsState: RemoteBackupsState = RemoteBackupsState.Idle,
    val restoringBackupFileName: String? = null,
    val lastBackupRestoreError: BackupRestoreError? = null,
    val attachmentSyncing: Boolean = false,
    val attachmentSyncSkippedNoPassphrase: Boolean = false,
    val lastAttachmentSyncSummary: AttachmentSyncSummary? = null,
    val lastAttachmentSyncError: String? = null,
)

/**
 * Coordinates encrypted WebDAV snapshot synchronization on Android:
 * - Credentials stored exclusively in [WebDavCredentialVault] (Android Keystore AES-GCM).
 * - Non-sensitive config stored in [WebDavSyncStore] (`sync.xml`, excluded from cloud backup).
 * - Debounced foreground sync on local edits with self-write suppression.
 * - Rolling remote backup listing and point-in-time rollback.
 */
class WebDavSyncManager(
    private val context: Context,
    private val repo: Repository,
    private val store: WebDavSyncStore,
    private val vault: WebDavCredentialVault,
    private val scope: CoroutineScope,
    private val client: WebDavClient = WebDavClient(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val debounceMs: Long = DEBOUNCE_MS,
    private val savePreRestoreSnapshot: (Snapshot) -> Result<File> = { snap ->
        AutoBackup.savePreRestoreSnapshot(context, snap, now = clock())
    },
) {
    private val _state = MutableStateFlow(WebDavSyncState(prefs = store.load()))
    val state: StateFlow<WebDavSyncState> = _state.asStateFlow()

    private val _attachmentRevision = MutableStateFlow(0L)
    val attachmentRevision: StateFlow<Long> = _attachmentRevision.asStateFlow()

    private val syncMutex = Mutex()
    private val attachmentSyncMutex = Mutex()
    private val downloadMapMutex = Mutex()
    private val remoteBackupLock = Any()
    private val backupsRefreshLock = Any()
    private val debounceLock = Any()
    private val backupsTargetGeneration = AtomicInteger(0)
    private val inFlightDownloads = ConcurrentHashMap<String, Deferred<AttachmentDownloadResult>>()
    private var inFlightBackupsRefresh: Deferred<Result<List<RemoteBackupInfo>>>? = null
    private var debounceJob: Job? = null
    private var flushJob: Job? = null
    private var pendingLocalEditSync = false
    private var remoteBackupJob: Job? = null

    private class PreRestoreSnapshotException(
        cause: Throwable,
    ) : IOException("Failed to save pre-restore snapshot", cause)

    private class CachedSnapshotHash(
        val snapshot: Snapshot,
        val hash: String,
    )

    private class PendingRemoteBackup(
        val config: WebDavConfig,
        val encodedPayload: ByteArray,
        val uploadedAt: Long,
    )

    @Volatile
    private var cachedSnapshotHash: CachedSnapshotHash? = null

    private val snapshotHashComputations = AtomicInteger(0)

    @Volatile
    private var applyingRemote = false

    @Volatile
    private var lastAttemptAt: Long? = null

    @Volatile
    private var consecutiveFailures: Int = 0

    fun storedPassword(): String = vault.webDavPassword().orEmpty()

    fun storedPassphrase(): String = vault.webDavPassphrase().orEmpty()

    suspend fun testConnection(
        serverUrl: String,
        username: String,
        password: String,
        remotePath: String,
        allowInsecureHttp: Boolean,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            _state.update { it.copy(testing = true, lastError = null) }
            try {
                val cfg =
                    WebDavConfig(
                        serverUrl = serverUrl.trim(),
                        username = username.trim(),
                        password = password,
                        remotePath = remotePath.trim().ifEmpty { WebDavConfig.DEFAULT_REMOTE_PATH },
                        allowInsecureHttp = allowInsecureHttp,
                    )
                client.testConnection(cfg)
                _state.update { it.copy(testing = false, connectionVerified = true, lastError = null) }
                Result.success(Unit)
            } catch (e: Exception) {
                val msg = localizedError(e)
                _state.update { it.copy(testing = false, connectionVerified = false, lastError = msg) }
                Result.failure(IllegalStateException(msg, e))
            }
        }

    fun saveConfig(
        serverUrl: String,
        username: String,
        password: String,
        remotePath: String,
        passphrase: String,
        allowInsecureHttp: Boolean,
        enabled: Boolean,
    ) {
        val prevPassphrase = vault.webDavPassphrase().orEmpty()
        vault.setWebDavPassword(password)
        vault.setWebDavPassphrase(passphrase)
        val current = _state.value.prefs
        val normalizedUrl = serverUrl.trim()
        val normalizedPath = remotePath.trim().ifEmpty { WebDavConfig.DEFAULT_REMOTE_PATH }
        val syncTargetChanged =
            current.serverUrl != normalizedUrl ||
                current.remotePath != normalizedPath ||
                prevPassphrase != passphrase
        if (syncTargetChanged) {
            SyncCrypto.clearKeyCache()
            backupsTargetGeneration.incrementAndGet()
            synchronized(backupsRefreshLock) {
                inFlightBackupsRefresh?.cancel()
                inFlightBackupsRefresh = null
            }
            synchronized(remoteBackupLock) {
                remoteBackupJob?.cancel()
                remoteBackupJob = null
            }
        }
        val updated =
            current.copy(
                serverUrl = normalizedUrl,
                username = username.trim(),
                remotePath = normalizedPath,
                allowInsecureHttp = allowInsecureHttp,
                hasPassphrase = passphrase.isNotEmpty(),
                enabled = enabled,
                lastEtag = if (syncTargetChanged) null else current.lastEtag,
                lastSyncedSnapshotHash = if (syncTargetChanged) null else current.lastSyncedSnapshotHash,
                lastSyncedAttachmentsHash = if (syncTargetChanged) null else current.lastSyncedAttachmentsHash,
                missingRemoteAttachments = if (syncTargetChanged) emptySet() else current.missingRemoteAttachments,
            )
        store.save(updated)
        resetFailureBackoff()
        _state.update {
            it.copy(
                prefs = updated,
                lastError = null,
                backupsState = if (syncTargetChanged) RemoteBackupsState.Idle else it.backupsState,
                lastBackupRestoreError = if (syncTargetChanged) null else it.lastBackupRestoreError,
                lastAttachmentSyncError = null,
                attachmentSyncSkippedNoPassphrase = if (passphrase.isNotEmpty()) false else it.attachmentSyncSkippedNoPassphrase,
            )
        }
    }

    fun setEnabled(enabled: Boolean) {
        val updated = _state.value.prefs.copy(enabled = enabled)
        store.save(updated)
        _state.update { it.copy(prefs = updated) }
        if (!enabled) {
            synchronized(debounceLock) {
                pendingLocalEditSync = false
                debounceJob?.cancel()
                debounceJob = null
            }
        }
    }

    fun onLocalSnapshotChanged() {
        if (applyingRemote) return
        val prefs = _state.value.prefs
        if (!prefs.enabled || !prefs.isConfigured) return
        synchronized(debounceLock) {
            pendingLocalEditSync = true
        }
        requestDebouncedSync(delayMs = debounceMs, respectResumeCooldown = false)
    }

    fun requestDebouncedSync(
        delayMs: Long = debounceMs,
        respectResumeCooldown: Boolean = false,
    ) {
        val prefs = _state.value.prefs
        if (!prefs.enabled || !prefs.isConfigured) return
        if (respectResumeCooldown && isWithinForegroundResumeCooldown(prefs)) return
        synchronized(debounceLock) {
            debounceJob?.cancel()
            debounceJob =
                scope.launch(Dispatchers.IO) {
                    delay(delayMs)
                    runCatching { syncNow() }
                }
        }
    }

    fun flushPendingSyncIfNeeded() {
        synchronized(debounceLock) {
            if (!pendingLocalEditSync) return
            pendingLocalEditSync = false
            debounceJob?.cancel()
            debounceJob = null
            val prefs = _state.value.prefs
            if (!prefs.enabled || !prefs.isConfigured) return
            flushJob =
                scope.launch(Dispatchers.IO) {
                    runCatching { syncNow() }
                }
        }
    }

    internal suspend fun awaitPendingDebouncedSync() {
        val (pendingDebounce, pendingFlush) = synchronized(debounceLock) { debounceJob to flushJob }
        pendingDebounce?.join()
        pendingFlush?.join()
    }

    internal suspend fun awaitPendingRemoteBackup() {
        val job = synchronized(remoteBackupLock) { remoteBackupJob }
        job?.join()
    }

    internal fun snapshotHashComputationCount(): Int = snapshotHashComputations.get()

    private fun cachedOrComputeSnapshotHash(snapshot: Snapshot): String {
        val cached = cachedSnapshotHash
        if (cached != null && cached.snapshot === snapshot) {
            return cached.hash
        }
        val computed = snapshotHash(snapshot)
        snapshotHashComputations.incrementAndGet()
        cachedSnapshotHash = CachedSnapshotHash(snapshot, computed)
        return computed
    }

    private fun launchRemoteBackup(pending: PendingRemoteBackup) {
        synchronized(remoteBackupLock) {
            if (remoteBackupJob?.isActive == true) return
            val generation = backupsTargetGeneration.get()
            val job =
                scope.launch(Dispatchers.IO) {
                    try {
                        client.writeRollingBackup(pending.config, pending.encodedPayload, pending.uploadedAt)
                        syncMutex.withLock {
                            synchronized(remoteBackupLock) {
                                if (!isActive || generation != backupsTargetGeneration.get()) return@synchronized
                                val latestPrefs = _state.value.prefs
                                val stillSameTarget =
                                    latestPrefs.isConfigured &&
                                        latestPrefs.serverUrl == pending.config.serverUrl &&
                                        latestPrefs.remotePath == pending.config.remotePath
                                if (stillSameTarget) {
                                    val updated = latestPrefs.copy(lastRemoteBackupAt = pending.uploadedAt)
                                    store.save(updated)
                                    _state.update { it.copy(prefs = updated) }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Best-effort rolling backup; leave lastRemoteBackupAt unchanged so next eligible upload retries.
                    }
                }
            remoteBackupJob = job
            job.invokeOnCompletion {
                synchronized(remoteBackupLock) {
                    if (remoteBackupJob === job) {
                        remoteBackupJob = null
                    }
                }
            }
        }
    }

    private fun resetFailureBackoff() {
        lastAttemptAt = null
        consecutiveFailures = 0
    }

    private fun isWithinForegroundResumeCooldown(prefs: WebDavPrefs): Boolean {
        val now = clock()
        val lastSyncAt = prefs.lastSyncAt
        if (lastSyncAt != null) {
            val elapsedSinceSuccess = now - lastSyncAt
            if (elapsedSinceSuccess in 0 until FOREGROUND_RESUME_COOLDOWN_MS) {
                return true
            }
        }
        val failures = consecutiveFailures
        val attemptAt = lastAttemptAt
        if (failures > 0 && attemptAt != null) {
            val backoffMs = failureBackoffMs(failures)
            val elapsedSinceAttempt = now - attemptAt
            if (elapsedSinceAttempt in 0 until backoffMs) {
                return true
            }
        }
        return false
    }

    suspend fun syncNow(): Result<WebDavSyncOutcome> =
        withContext(Dispatchers.IO) {
            var pendingRemoteBackup: PendingRemoteBackup? = null
            val result =
                syncMutex.withLock {
                    val prefs = _state.value.prefs
                    if (!prefs.isConfigured) {
                        return@withLock Result.failure(IllegalStateException(context.getString(R.string.webdav_error_not_configured)))
                    }
                    repo.ready.first { it }
                    _state.update { it.copy(syncing = true, lastError = null) }
                    try {
                        val cfg = currentConfig(prefs)
                        val now = clock()
                        val shouldBackup =
                            prefs.lastRemoteBackupAt == null || (now - prefs.lastRemoteBackupAt) >= REMOTE_BACKUP_INTERVAL_MS
                        synchronized(debounceLock) {
                            pendingLocalEditSync = false
                        }
                        val localSnapshotBeforeSync = repo.snapshot.value
                        val canCheckConditionalEtag =
                            !prefs.lastEtag.isNullOrBlank() && prefs.lastSyncedSnapshotHash != null
                        val localHashBeforeSync =
                            if (canCheckConditionalEtag) {
                                cachedOrComputeSnapshotHash(localSnapshotBeforeSync)
                            } else {
                                null
                            }
                        val localMatchesLastSynced =
                            localHashBeforeSync != null && prefs.lastSyncedSnapshotHash == localHashBeforeSync
                        val conditionalEtag =
                            prefs.lastEtag?.takeIf { it.isNotBlank() && localMatchesLastSynced }
                        val optimisticPutEtag =
                            prefs.lastEtag?.takeIf {
                                it.isNotBlank() && localHashBeforeSync != null && !localMatchesLastSynced
                            }
                        var snapshotReadBySync: Snapshot? = null
                        val shouldScheduleBackup = shouldBackup && cfg.remoteBackupKeep > 0

                        val outcome =
                            client.sync(
                                config = cfg,
                                localProvider = {
                                    repo.snapshot.value.also { snapshotReadBySync = it } to emptyList()
                                },
                                onApplyRemote = { mergeResult ->
                                    applyingRemote = true
                                    try {
                                        runBlocking {
                                            if (mergeResult.discardPristineLocal) {
                                                repo.discardAllLocal()
                                            }
                                            if (mergeResult.toApplyLocally.isNotEmpty()) {
                                                repo.applyRemote(mergeResult.toApplyLocally)
                                            }
                                        }
                                    } finally {
                                        applyingRemote = false
                                    }
                                },
                                shouldWriteRemoteBackup = false,
                                lastEtag = conditionalEtag,
                                optimisticPutEtag = optimisticPutEtag,
                                onUploadedPayload =
                                    if (shouldScheduleBackup) {
                                        { payload, uploadedAt ->
                                            pendingRemoteBackup = PendingRemoteBackup(cfg, payload, uploadedAt)
                                        }
                                    } else {
                                        null
                                    },
                            )

                        val isIdle304 =
                            conditionalEtag != null &&
                                outcome.mergeResult.pulledCount == 0 &&
                                outcome.mergeResult.pushedCount == 0 &&
                                outcome.mergeResult.conflictCount == 0 &&
                                !outcome.mergeResult.discardPristineLocal
                        val noRemoteApplied =
                            outcome.mergeResult.toApplyLocally.isEmpty() && !outcome.mergeResult.discardPristineLocal
                        val syncedLocalSnapshot = snapshotReadBySync
                        val postSyncHash =
                            when {
                                isIdle304 -> {
                                    localHashBeforeSync!!
                                }

                                noRemoteApplied &&
                                    syncedLocalSnapshot === localSnapshotBeforeSync &&
                                    repo.snapshot.value === localSnapshotBeforeSync -> {
                                    localHashBeforeSync ?: cachedOrComputeSnapshotHash(localSnapshotBeforeSync)
                                }

                                noRemoteApplied &&
                                    syncedLocalSnapshot != null &&
                                    repo.snapshot.value === syncedLocalSnapshot -> {
                                    cachedOrComputeSnapshotHash(syncedLocalSnapshot)
                                }

                                else -> {
                                    cachedOrComputeSnapshotHash(outcome.mergeResult.mergedSnapshot)
                                }
                            }
                        val nextPrefs =
                            prefs.copy(
                                lastSyncAt = outcome.syncedAt,
                                lastPulledCount = outcome.mergeResult.pulledCount,
                                lastPushedCount = outcome.mergeResult.pushedCount,
                                lastConflictCount = outcome.mergeResult.conflictCount,
                                lastEtag = outcome.etag,
                                lastSyncedSnapshotHash = postSyncHash,
                            )
                        val persistedSyncFieldsUnchanged =
                            prefs.lastSyncAt != null &&
                                prefs.lastPulledCount == nextPrefs.lastPulledCount &&
                                prefs.lastPushedCount == nextPrefs.lastPushedCount &&
                                prefs.lastConflictCount == nextPrefs.lastConflictCount &&
                                prefs.lastEtag == nextPrefs.lastEtag &&
                                prefs.lastSyncedSnapshotHash == nextPrefs.lastSyncedSnapshotHash
                        val referencedAfterSync =
                            AttachmentRefs.referencedFileNames(outcome.mergeResult.mergedSnapshot, includeDeleted = false)
                        val localFilesAfterSync =
                            if (!cfg.passphrase.isNullOrEmpty() && referencedAfterSync.isNotEmpty()) {
                                Attachments.listFileNames(context)
                            } else {
                                emptySet()
                            }
                        val attachmentsAlreadyReconciled =
                            if (cfg.passphrase.isNullOrEmpty()) {
                                _state.value.attachmentSyncSkippedNoPassphrase == referencedAfterSync.isNotEmpty()
                            } else {
                                val hashCurrent =
                                    prefs.lastSyncedAttachmentsHash != null &&
                                        prefs.lastSyncedAttachmentsHash == attachmentsHash(referencedAfterSync)
                                hashCurrent &&
                                    referencedAfterSync.none {
                                        it !in localFilesAfterSync && it !in prefs.missingRemoteAttachments
                                    }
                            }
                        val skipIdlePersist = isIdle304 && persistedSyncFieldsUnchanged && attachmentsAlreadyReconciled
                        if (!skipIdlePersist) {
                            store.save(nextPrefs)
                        }
                        resetFailureBackoff()
                        _state.update { it.copy(prefs = nextPrefs, syncing = false, lastError = null, connectionVerified = true) }
                        if (!(isIdle304 && attachmentsAlreadyReconciled)) {
                            scheduleBackgroundAttachmentSync(
                                snapshot = outcome.mergeResult.mergedSnapshot,
                                preloadedLocalFiles =
                                    if (!cfg.passphrase.isNullOrEmpty() && referencedAfterSync.isNotEmpty()) {
                                        localFilesAfterSync
                                    } else {
                                        null
                                    },
                            )
                        }
                        Result.success(outcome)
                    } catch (e: Exception) {
                        lastAttemptAt = clock()
                        consecutiveFailures += 1
                        val msg = localizedError(e)
                        Telemetry.captureException("WebDavSync", e)
                        _state.update { it.copy(syncing = false, lastError = msg) }
                        Result.failure(IllegalStateException(msg, e))
                    }
                }
            pendingRemoteBackup?.let { launchRemoteBackup(it) }
            result
        }

    internal fun scheduleBackgroundAttachmentSync(
        snapshot: Snapshot,
        force: Boolean = false,
        preloadedLocalFiles: Set<String>? = null,
    ) {
        val prefs = _state.value.prefs
        if (!prefs.isConfigured) return
        val referenced = AttachmentRefs.referencedFileNames(snapshot, includeDeleted = false)
        val cfg = currentConfig(prefs)
        if (cfg.passphrase.isNullOrEmpty()) {
            _state.update {
                it.copy(
                    attachmentSyncSkippedNoPassphrase = referenced.isNotEmpty(),
                    lastAttachmentSyncError = null,
                )
            }
            return
        }
        _state.update { it.copy(attachmentSyncSkippedNoPassphrase = false) }
        val currentAttachmentsHash = attachmentsHash(referenced)
        val hashChanged = currentAttachmentsHash != prefs.lastSyncedAttachmentsHash
        val localFiles =
            when {
                referenced.isEmpty() -> emptySet()
                preloadedLocalFiles != null -> preloadedLocalFiles
                else -> Attachments.listFileNames(context)
            }
        val acknowledgedMissing = if (hashChanged) emptySet() else prefs.missingRemoteAttachments
        val needsAttachmentSync =
            force ||
                hashChanged ||
                referenced.any { it !in localFiles && it !in acknowledgedMissing }
        if (needsAttachmentSync) {
            PeriodicSync.enqueueWebDavAttachmentSync(context)
        }
    }

    /**
     * Ensures [fileName] is present in local attachment storage, downloading and decrypting it
     * on demand from WebDAV when missing. Concurrent callers for the same [fileName] share a single
     * transfer to avoid duplicate network traffic and file races.
     */
    suspend fun ensureAttachmentDownloaded(fileName: String): AttachmentDownloadResult {
        if (!isSafeAttachmentFileName(fileName)) return AttachmentDownloadResult.NotFound
        val existsLocally = withContext(Dispatchers.IO) { Attachments.exists(context, fileName) }
        if (existsLocally) return AttachmentDownloadResult.Success

        val deferred =
            downloadMapMutex.withLock {
                inFlightDownloads[fileName]?.takeIf { it.isActive }
                    ?: scope
                        .async(Dispatchers.IO) {
                            try {
                                downloadAttachmentInternal(fileName)
                            } finally {
                                withContext(NonCancellable) {
                                    downloadMapMutex.withLock {
                                        if (inFlightDownloads[fileName] === coroutineContext[Job]) {
                                            inFlightDownloads.remove(fileName)
                                        }
                                    }
                                }
                            }
                        }.also { created ->
                            inFlightDownloads[fileName] = created
                        }
            }
        return deferred.await()
    }

    private fun downloadAttachmentInternal(fileName: String): AttachmentDownloadResult {
        if (Attachments.exists(context, fileName)) return AttachmentDownloadResult.Success
        val prefs = _state.value.prefs
        if (!prefs.isConfigured) return AttachmentDownloadResult.NotConfigured
        val cfg = currentConfig(prefs)
        if (cfg.passphrase.isNullOrEmpty()) {
            _state.update { it.copy(attachmentSyncSkippedNoPassphrase = true) }
            return AttachmentDownloadResult.MissingPassphrase
        }
        return try {
            val downloaded =
                client.downloadAttachment(cfg, fileName) { writer ->
                    Attachments.writeStream(context, fileName, writer = writer)
                }
            when (downloaded) {
                null -> {
                    AttachmentDownloadResult.NotFound
                }

                false -> {
                    AttachmentDownloadResult.Error(context.getString(R.string.attachment_failed))
                }

                true -> {
                    _attachmentRevision.update { it + 1L }
                    AttachmentDownloadResult.Success
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is WebDavException && e.code == WebDavErrorCode.NOT_FOUND) {
                AttachmentDownloadResult.NotFound
            } else {
                Telemetry.captureException("WebDavAttachmentDownload", e)
                AttachmentDownloadResult.Error(localizedError(e))
            }
        }
    }

    /**
     * Runs encrypted attachment upload/download/orphan-cleanup inside [WebDavAttachmentSyncWorker]
     * (or manually from Sync settings) using the latest repository snapshot and active WebDAV configuration.
     * Persists [WebDavPrefs.lastSyncedAttachmentsHash] only when all transfers succeed and no
     * referenced attachments remain missing locally.
     */
    suspend fun syncAttachmentsNow(requireEnabled: Boolean = true): Result<AttachmentSyncSummary> =
        withContext(Dispatchers.IO) {
            attachmentSyncMutex.withLock {
                val prefs = _state.value.prefs
                if (!prefs.isConfigured || (requireEnabled && !prefs.enabled)) {
                    return@withLock Result.success(AttachmentSyncSummary())
                }
                repo.ready.first { it }
                val snapshot = repo.snapshot.value
                val referenced = AttachmentRefs.referencedFileNames(snapshot, includeDeleted = false)
                val cfg = currentConfig(prefs)
                if (cfg.passphrase.isNullOrEmpty()) {
                    _state.update {
                        it.copy(
                            attachmentSyncing = false,
                            attachmentSyncSkippedNoPassphrase = referenced.isNotEmpty(),
                            lastAttachmentSyncError = null,
                        )
                    }
                    return@withLock Result.success(AttachmentSyncSummary())
                }
                _state.update {
                    it.copy(
                        attachmentSyncing = true,
                        attachmentSyncSkippedNoPassphrase = false,
                        lastAttachmentSyncError = null,
                    )
                }
                try {
                    val localFilesBefore = Attachments.listFileNames(context)
                    val summary =
                        client.syncAttachments(
                            config = cfg,
                            snapshot = snapshot,
                            hasLocal = { fileName -> fileName in localFilesBefore },
                            openLocal = { fileName ->
                                val size = Attachments.fileLength(context, fileName)
                                if (size == null || size <= 0L) {
                                    null
                                } else {
                                    LocalAttachmentInput(sizeBytes = size) {
                                        Attachments.openInputStream(context, fileName)
                                    }
                                }
                            },
                            writeLocalStream = { fileName, writer ->
                                Attachments.writeStream(context, fileName, writer = writer).also { written ->
                                    if (written) _attachmentRevision.update { it + 1L }
                                }
                            },
                            maxConcurrency = ANDROID_ATTACHMENT_UPLOAD_CONCURRENCY,
                            maxDownloadConcurrency = ANDROID_ATTACHMENT_DOWNLOAD_CONCURRENCY,
                            maxInFlightBytes = ANDROID_ATTACHMENT_MEMORY_BUDGET_BYTES,
                        )
                    if (summary.failedTransfers > 0) {
                        val err =
                            summary.lastError
                                ?: IllegalStateException("WebDAV attachment sync had ${summary.failedTransfers} failed transfer(s)")
                        val msg = localizedError(err)
                        Telemetry.captureException("WebDavAttachmentSync", err)
                        _state.update {
                            it.copy(
                                attachmentSyncing = false,
                                lastAttachmentSyncSummary = summary,
                                lastAttachmentSyncError = msg,
                            )
                        }
                        return@withLock Result.failure(err)
                    }
                    val localFilesAfter = Attachments.listFileNames(context)
                    val missingLocallyAfter = referenced.filterTo(LinkedHashSet()) { it !in localFilesAfter }
                    val unresolvedMissing = missingLocallyAfter - summary.missingRemote
                    if (unresolvedMissing.isEmpty()) {
                        val syncedHash = attachmentsHash(referenced)
                        val reconciledMissingRemote = missingLocallyAfter.intersect(summary.missingRemote)
                        syncMutex.withLock {
                            val latestPrefs = _state.value.prefs
                            val stillSameTarget =
                                latestPrefs.isConfigured &&
                                    (!requireEnabled || latestPrefs.enabled) &&
                                    latestPrefs.serverUrl == prefs.serverUrl &&
                                    latestPrefs.remotePath == prefs.remotePath &&
                                    vault.webDavPassphrase()?.takeIf { it.isNotEmpty() } == cfg.passphrase
                            if (stillSameTarget) {
                                val updated =
                                    latestPrefs.copy(
                                        lastSyncedAttachmentsHash = syncedHash,
                                        missingRemoteAttachments = reconciledMissingRemote,
                                    )
                                store.save(updated)
                                _state.update { it.copy(prefs = updated) }
                            }
                        }
                    }
                    _state.update {
                        it.copy(
                            attachmentSyncing = false,
                            lastAttachmentSyncSummary = summary,
                            lastAttachmentSyncError = null,
                        )
                    }
                    Result.success(summary)
                } catch (e: CancellationException) {
                    _state.update { it.copy(attachmentSyncing = false) }
                    throw e
                } catch (e: Exception) {
                    val msg = localizedError(e)
                    Telemetry.captureException("WebDavAttachmentSync", e)
                    _state.update {
                        it.copy(
                            attachmentSyncing = false,
                            lastAttachmentSyncError = msg,
                        )
                    }
                    Result.failure(e)
                }
            }
        }

    suspend fun refreshRemoteBackups(): Result<List<RemoteBackupInfo>> {
        val prefs = _state.value.prefs
        if (!prefs.isConfigured) return Result.success(emptyList())
        val deferred =
            synchronized(backupsRefreshLock) {
                inFlightBackupsRefresh?.takeIf { it.isActive }
                    ?: run {
                        val generation = backupsTargetGeneration.get()
                        _state.update {
                            if (generation == backupsTargetGeneration.get()) {
                                it.copy(backupsState = RemoteBackupsState.Loading)
                            } else {
                                it
                            }
                        }
                        val created =
                            scope.async(Dispatchers.IO) {
                                try {
                                    val list = client.listRemoteBackups(currentConfig(prefs))
                                    if (generation == backupsTargetGeneration.get()) {
                                        _state.update { it.copy(backupsState = RemoteBackupsState.Loaded(list)) }
                                    }
                                    Result.success(list)
                                } catch (e: CancellationException) {
                                    if (generation == backupsTargetGeneration.get()) {
                                        _state.update { current ->
                                            if (current.backupsState is RemoteBackupsState.Loading) {
                                                current.copy(backupsState = RemoteBackupsState.Idle)
                                            } else {
                                                current
                                            }
                                        }
                                    }
                                    throw e
                                } catch (e: Exception) {
                                    val msg = localizedError(e)
                                    if (generation == backupsTargetGeneration.get()) {
                                        _state.update { it.copy(backupsState = RemoteBackupsState.Error(msg)) }
                                    }
                                    Result.failure(IllegalStateException(msg, e))
                                } finally {
                                    synchronized(backupsRefreshLock) {
                                        if (inFlightBackupsRefresh === coroutineContext[Job]) {
                                            inFlightBackupsRefresh = null
                                        }
                                    }
                                }
                            }
                        inFlightBackupsRefresh = created
                        created
                    }
            }
        return deferred.await()
    }

    suspend fun restoreRemoteBackup(fileName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            syncMutex.withLock {
                val prefs = _state.value.prefs
                if (!prefs.isConfigured) {
                    return@withLock Result.failure(IllegalStateException(context.getString(R.string.webdav_error_not_configured)))
                }
                _state.update {
                    it.copy(
                        syncing = true,
                        restoringBackupFileName = fileName,
                        lastBackupRestoreError = null,
                    )
                }
                try {
                    val cfg = currentConfig(prefs)
                    val bundle = client.fetchRemoteBackup(cfg, fileName)
                    savePreRestoreSnapshot(repo.snapshot.value).getOrElse { cause ->
                        throw PreRestoreSnapshotException(cause)
                    }
                    val etag = client.pushSnapshotDirect(cfg, bundle.snapshot)
                    applyingRemote = true
                    try {
                        repo.replaceAll(bundle.snapshot)
                    } finally {
                        applyingRemote = false
                    }
                    val now = clock()
                    val nextPrefs =
                        prefs.copy(
                            lastSyncAt = now,
                            lastPulledCount = bundle.snapshot.allRecords().size,
                            lastPushedCount = 0,
                            lastConflictCount = 0,
                            lastEtag = etag,
                            lastSyncedSnapshotHash = cachedOrComputeSnapshotHash(bundle.snapshot),
                            lastSyncedAttachmentsHash = null,
                            missingRemoteAttachments = emptySet(),
                        )
                    store.save(nextPrefs)
                    resetFailureBackoff()
                    _state.update {
                        it.copy(
                            prefs = nextPrefs,
                            syncing = false,
                            restoringBackupFileName = null,
                            lastError = null,
                            lastBackupRestoreError = null,
                        )
                    }
                    val restoredReferenced = AttachmentRefs.referencedFileNames(bundle.snapshot, includeDeleted = false)
                    if (restoredReferenced.isNotEmpty()) {
                        scheduleBackgroundAttachmentSync(bundle.snapshot, force = true)
                    } else {
                        _state.update {
                            it.copy(
                                attachmentSyncSkippedNoPassphrase = false,
                                lastAttachmentSyncError = null,
                            )
                        }
                    }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    _state.update { it.copy(syncing = false, restoringBackupFileName = null) }
                    throw e
                } catch (e: Exception) {
                    val msg = localizedError(e)
                    Telemetry.captureException("WebDavSync.Restore", e)
                    _state.update {
                        it.copy(
                            syncing = false,
                            restoringBackupFileName = null,
                            lastBackupRestoreError = BackupRestoreError(fileName = fileName, message = msg),
                        )
                    }
                    Result.failure(IllegalStateException(msg, e))
                }
            }
        }

    /** Disconnects WebDAV sync without deleting local SQLite data or remote WebDAV files; wipes credentials immediately. */
    fun disconnect() {
        synchronized(debounceLock) {
            pendingLocalEditSync = false
            debounceJob?.cancel()
            debounceJob = null
            flushJob?.cancel()
            flushJob = null
        }
        backupsTargetGeneration.incrementAndGet()
        synchronized(backupsRefreshLock) {
            inFlightBackupsRefresh?.cancel()
            inFlightBackupsRefresh = null
        }
        synchronized(remoteBackupLock) {
            remoteBackupJob?.cancel()
            remoteBackupJob = null
            vault.clearWebDavCredentials()
            SyncCrypto.clearKeyCache()
            store.clear()
            _state.value = WebDavSyncState(prefs = WebDavPrefs())
        }
        cachedSnapshotHash = null
        inFlightDownloads.values.toList().forEach { it.cancel() }
        inFlightDownloads.clear()
        resetFailureBackoff()
        PeriodicSync.cancelWebDavAttachmentSync(context)
    }

    private fun currentConfig(prefs: WebDavPrefs): WebDavConfig =
        WebDavConfig(
            serverUrl = prefs.serverUrl,
            username = prefs.username,
            password = vault.webDavPassword().orEmpty(),
            remotePath = prefs.remotePath,
            passphrase = vault.webDavPassphrase()?.takeIf { it.isNotEmpty() },
            allowInsecureHttp = prefs.allowInsecureHttp,
            remoteBackupKeep = prefs.remoteBackupKeep,
        )

    private fun localizedError(e: Throwable): String {
        if (e is PreRestoreSnapshotException) {
            return context.getString(R.string.webdav_error_pre_restore_snapshot_failed)
        }
        val crypto = e as? SyncCryptoException ?: e.cause as? SyncCryptoException
        if (crypto != null) {
            return when (crypto.code) {
                SyncCryptoErrorCode.PASSPHRASE_REQUIRED -> context.getString(R.string.webdav_error_passphrase_required)
                SyncCryptoErrorCode.ENCRYPTION_REQUIRED -> context.getString(R.string.webdav_error_encryption_required)
                SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED -> context.getString(R.string.webdav_error_wrong_passphrase)
                SyncCryptoErrorCode.UNSUPPORTED_FORMAT -> context.getString(R.string.webdav_error_unsupported_format)
                SyncCryptoErrorCode.INVALID_PAYLOAD -> context.getString(R.string.webdav_error_invalid_payload)
            }
        }
        val dav = e as? WebDavException
        if (dav != null) {
            return when (dav.code) {
                WebDavErrorCode.INVALID_URL -> context.getString(R.string.webdav_error_invalid_url)
                WebDavErrorCode.INSECURE_HTTP_NOT_ALLOWED -> context.getString(R.string.webdav_error_https_required)
                WebDavErrorCode.AUTH_FAILED -> context.getString(R.string.webdav_error_auth_failed)
                WebDavErrorCode.FORBIDDEN -> context.getString(R.string.webdav_error_forbidden)
                WebDavErrorCode.NOT_FOUND -> context.getString(R.string.webdav_error_not_found)
                WebDavErrorCode.CONFLICT_PRECONDITION_FAILED -> context.getString(R.string.webdav_error_conflict)
                WebDavErrorCode.RATE_LIMITED -> context.getString(R.string.webdav_error_rate_limited)
                WebDavErrorCode.SERVER_ERROR -> context.getString(R.string.webdav_error_server, dav.statusCode ?: 500)
                WebDavErrorCode.NETWORK_ERROR -> context.getString(R.string.webdav_error_network)
                WebDavErrorCode.CRYPTO_ERROR -> context.getString(R.string.webdav_error_wrong_passphrase)
            }
        }
        return context.getString(R.string.webdav_error_network)
    }

    companion object {
        const val DEBOUNCE_MS = 15_000L
        const val FOREGROUND_RESUME_COOLDOWN_MS = 10L * 60L * 1000L
        const val FAILURE_BACKOFF_BASE_MS = 60_000L
        const val REMOTE_BACKUP_INTERVAL_MS = 24L * 60L * 60L * 1000L
        const val ANDROID_ATTACHMENT_UPLOAD_CONCURRENCY = 2
        const val ANDROID_ATTACHMENT_DOWNLOAD_CONCURRENCY = 1
        const val ANDROID_ATTACHMENT_MEMORY_BUDGET_BYTES = 24L * 1024L * 1024L

        internal fun failureBackoffMs(failures: Int): Long {
            if (failures <= 0) return 0L
            val shift = (failures - 1).coerceAtMost(10)
            return minOf(FAILURE_BACKOFF_BASE_MS shl shift, FOREGROUND_RESUME_COOLDOWN_MS)
        }

        private val NOOP_OUTPUT_STREAM =
            object : OutputStream() {
                override fun write(b: Int) = Unit

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) = Unit
            }

        @OptIn(ExperimentalSerializationApi::class)
        internal fun snapshotHash(snapshot: Snapshot): String {
            val canonical =
                Snapshot(
                    semesters = snapshot.semesters.sortedBy { it.id },
                    courses = snapshot.courses.sortedBy { it.id },
                    exceptions = snapshot.exceptions.sortedBy { it.id },
                    events = snapshot.events.sortedBy { it.id },
                    tasks = snapshot.tasks.sortedBy { it.id },
                    lists = snapshot.lists.sortedBy { it.id },
                    focusSessions = snapshot.focusSessions.sortedBy { it.id },
                    taskTemplates = snapshot.taskTemplates.sortedBy { it.id },
                )
            val digest = MessageDigest.getInstance("SHA-256")
            val digestStream = DigestOutputStream(NOOP_OUTPUT_STREAM, digest)
            MintJson.encodeToStream(Snapshot.serializer(), canonical, digestStream)
            digestStream.flush()
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        internal fun attachmentsHash(referencedFileNames: Set<String>): String {
            val canonical = referencedFileNames.sorted().joinToString("\n")
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(canonical.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }
}
