package app.goke.sync

import android.content.Context
import androidx.core.content.edit
import app.goke.core.sync.WebDavConfig

/** Non-sensitive WebDAV sync configuration & status persisted in `sync.xml` (excluded from device backup). */
data class WebDavPrefs(
    val serverUrl: String = "",
    val username: String = "",
    val remotePath: String = WebDavConfig.DEFAULT_REMOTE_PATH,
    val enabled: Boolean = false,
    val allowInsecureHttp: Boolean = false,
    val hasPassphrase: Boolean = false,
    val remoteBackupKeep: Int = WebDavConfig.DEFAULT_BACKUP_KEEP,
    val lastSyncAt: Long? = null,
    val lastPulledCount: Int = 0,
    val lastPushedCount: Int = 0,
    val lastConflictCount: Int = 0,
    val lastEtag: String? = null,
    val lastSyncedSnapshotHash: String? = null,
    val lastSyncedAttachmentsHash: String? = null,
    val missingRemoteAttachments: Set<String> = emptySet(),
    val lastRemoteBackupAt: Long? = null,
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank()
}

class WebDavSyncStore(
    context: Context,
) {
    private val sp = context.getSharedPreferences("sync", Context.MODE_PRIVATE)

    fun load(): WebDavPrefs =
        WebDavPrefs(
            serverUrl = sp.getString(KEY_SERVER_URL, "") ?: "",
            username = sp.getString(KEY_USERNAME, "") ?: "",
            remotePath = sp.getString(KEY_REMOTE_PATH, WebDavConfig.DEFAULT_REMOTE_PATH) ?: WebDavConfig.DEFAULT_REMOTE_PATH,
            enabled = sp.getBoolean(KEY_ENABLED, false),
            allowInsecureHttp = sp.getBoolean(KEY_ALLOW_HTTP, false),
            hasPassphrase = sp.getBoolean(KEY_HAS_PASSPHRASE, false),
            remoteBackupKeep = sp.getInt(KEY_BACKUP_KEEP, WebDavConfig.DEFAULT_BACKUP_KEEP).coerceIn(0, 20),
            lastSyncAt = sp.getLong(KEY_LAST_SYNC_AT, -1L).takeIf { it > 0L },
            lastPulledCount = sp.getInt(KEY_LAST_PULLED, 0),
            lastPushedCount = sp.getInt(KEY_LAST_PUSHED, 0),
            lastConflictCount = sp.getInt(KEY_LAST_CONFLICT, 0),
            lastEtag = sp.getString(KEY_LAST_ETAG, null),
            lastSyncedSnapshotHash = sp.getString(KEY_LAST_SYNCED_SNAPSHOT_HASH, null),
            lastSyncedAttachmentsHash = sp.getString(KEY_LAST_SYNCED_ATTACHMENTS_HASH, null),
            missingRemoteAttachments =
                sp.getStringSet(KEY_MISSING_REMOTE_ATTACHMENTS, null)?.toSet().orEmpty(),
            lastRemoteBackupAt = sp.getLong(KEY_LAST_BACKUP_AT, -1L).takeIf { it > 0L },
        )

    fun save(prefs: WebDavPrefs) {
        sp.edit {
            putString(KEY_SERVER_URL, prefs.serverUrl)
            putString(KEY_USERNAME, prefs.username)
            putString(KEY_REMOTE_PATH, prefs.remotePath)
            putBoolean(KEY_ENABLED, prefs.enabled)
            putBoolean(KEY_ALLOW_HTTP, prefs.allowInsecureHttp)
            putBoolean(KEY_HAS_PASSPHRASE, prefs.hasPassphrase)
            putInt(KEY_BACKUP_KEEP, prefs.remoteBackupKeep)
            if (prefs.lastSyncAt != null) putLong(KEY_LAST_SYNC_AT, prefs.lastSyncAt) else remove(KEY_LAST_SYNC_AT)
            putInt(KEY_LAST_PULLED, prefs.lastPulledCount)
            putInt(KEY_LAST_PUSHED, prefs.lastPushedCount)
            putInt(KEY_LAST_CONFLICT, prefs.lastConflictCount)
            if (prefs.lastEtag != null) putString(KEY_LAST_ETAG, prefs.lastEtag) else remove(KEY_LAST_ETAG)
            if (prefs.lastSyncedSnapshotHash != null) {
                putString(KEY_LAST_SYNCED_SNAPSHOT_HASH, prefs.lastSyncedSnapshotHash)
            } else {
                remove(KEY_LAST_SYNCED_SNAPSHOT_HASH)
            }
            if (prefs.lastSyncedAttachmentsHash != null) {
                putString(KEY_LAST_SYNCED_ATTACHMENTS_HASH, prefs.lastSyncedAttachmentsHash)
            } else {
                remove(KEY_LAST_SYNCED_ATTACHMENTS_HASH)
            }
            if (prefs.missingRemoteAttachments.isNotEmpty()) {
                putStringSet(KEY_MISSING_REMOTE_ATTACHMENTS, LinkedHashSet(prefs.missingRemoteAttachments))
            } else {
                remove(KEY_MISSING_REMOTE_ATTACHMENTS)
            }
            if (prefs.lastRemoteBackupAt != null) putLong(KEY_LAST_BACKUP_AT, prefs.lastRemoteBackupAt) else remove(KEY_LAST_BACKUP_AT)
        }
    }

    fun clear() {
        sp.edit {
            remove(KEY_SERVER_URL)
            remove(KEY_USERNAME)
            remove(KEY_REMOTE_PATH)
            remove(KEY_ENABLED)
            remove(KEY_ALLOW_HTTP)
            remove(KEY_HAS_PASSPHRASE)
            remove(KEY_BACKUP_KEEP)
            remove(KEY_LAST_SYNC_AT)
            remove(KEY_LAST_PULLED)
            remove(KEY_LAST_PUSHED)
            remove(KEY_LAST_CONFLICT)
            remove(KEY_LAST_ETAG)
            remove(KEY_LAST_SYNCED_SNAPSHOT_HASH)
            remove(KEY_LAST_SYNCED_ATTACHMENTS_HASH)
            remove(KEY_MISSING_REMOTE_ATTACHMENTS)
            remove(KEY_LAST_BACKUP_AT)
        }
    }

    companion object {
        private const val KEY_SERVER_URL = "webdav_server_url"
        private const val KEY_USERNAME = "webdav_username"
        private const val KEY_REMOTE_PATH = "webdav_remote_path"
        private const val KEY_ENABLED = "webdav_enabled"
        private const val KEY_ALLOW_HTTP = "webdav_allow_http"
        private const val KEY_HAS_PASSPHRASE = "webdav_has_passphrase"
        private const val KEY_BACKUP_KEEP = "webdav_backup_keep"
        private const val KEY_LAST_SYNC_AT = "webdav_last_sync_at"
        private const val KEY_LAST_PULLED = "webdav_last_pulled"
        private const val KEY_LAST_PUSHED = "webdav_last_pushed"
        private const val KEY_LAST_CONFLICT = "webdav_last_conflict"
        private const val KEY_LAST_ETAG = "webdav_last_etag"
        private const val KEY_LAST_SYNCED_SNAPSHOT_HASH = "webdav_last_synced_snapshot_hash"
        private const val KEY_LAST_SYNCED_ATTACHMENTS_HASH = "webdav_last_synced_attachments_hash"
        private const val KEY_MISSING_REMOTE_ATTACHMENTS = "webdav_missing_remote_attachments"
        private const val KEY_LAST_BACKUP_AT = "webdav_last_backup_at"
    }
}
