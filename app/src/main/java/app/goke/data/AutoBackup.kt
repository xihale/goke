package app.goke.data

import android.content.Context
import androidx.core.content.edit
import app.goke.core.export.ExportBundle
import app.goke.core.model.Snapshot
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 自动备份：数据变化时检查（节流为每天一次），把全量快照写成
 * ExportBundle JSON 到应用专属外部目录 `backup/`，保留最近 [Settings.backupKeep] 份。
 * 目录卸载即删——是「防手滑」而不是异地容灾；正式迁移仍走「数据与备份」的手动导出。
 */
object AutoBackup {
    private const val INTERVAL_MS = 20 * 3600_000L
    const val PRE_RESTORE_KEEP = 10
    private const val AUTO_PREFIX = "goke-"
    private const val MANUAL_PREFIX = "goke-manual-"
    private const val PRE_RESTORE_PREFIX = "pre-restore-"
    private const val JSON_SUFFIX = ".json"
    private val AUTO_STAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US)
    private val SECOND_STAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)

    enum class BackupKind {
        AUTO,
        MANUAL,
        PRE_RESTORE,
    }

    data class LocalBackupEntry(
        val file: File,
        val name: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val kind: BackupKind,
    )

    internal fun backupDir(ctx: Context): File? = ctx.getExternalFilesDir(null)?.resolve("backup")

    internal fun formatAutoBackupStamp(epochMs: Long): String =
        Instant
            .ofEpochMilli(epochMs)
            .atZone(ZoneId.systemDefault())
            .format(AUTO_STAMP_FORMATTER)

    fun maybeRun(
        ctx: Context,
        snap: Snapshot,
        st: Settings,
    ) {
        if (!st.autoBackup) return
        val sp = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - sp.getLong("last", 0) < INTERVAL_MS) return
        val dir = backupDir(ctx) ?: return
        runCatching {
            dir.mkdirs()
            val stamp = formatAutoBackupStamp(now)
            File(dir, "$AUTO_PREFIX$stamp$JSON_SUFFIX").writeText(
                ExportBundle(exportedAt = now, snapshot = snap).toJson(),
                Charsets.UTF_8,
            )
            sp.edit { putLong("last", now) }
            pruneByPrefix(dir, AUTO_PREFIX, st.backupKeep.coerceAtLeast(1))
        }
    }

    fun listBackups(ctx: Context): List<LocalBackupEntry> {
        val dir = backupDir(ctx) ?: return emptyList()
        return listBackupsInDir(dir)
    }

    internal fun listBackupsInDir(dir: File): List<LocalBackupEntry> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files =
            dir.listFiles { f ->
                f.isFile &&
                    f.name.endsWith(JSON_SUFFIX) &&
                    (f.name.startsWith(AUTO_PREFIX) || f.name.startsWith(PRE_RESTORE_PREFIX))
            } ?: return emptyList()
        return files
            .map { file ->
                LocalBackupEntry(
                    file = file,
                    name = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    kind =
                        when {
                            file.name.startsWith(PRE_RESTORE_PREFIX) -> BackupKind.PRE_RESTORE
                            file.name.startsWith(MANUAL_PREFIX) -> BackupKind.MANUAL
                            else -> BackupKind.AUTO
                        },
                )
            }.sortedWith(
                compareByDescending<LocalBackupEntry> { it.lastModifiedMs }
                    .thenByDescending { it.name },
            )
    }

    fun deleteBackup(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    fun saveManualBackup(
        ctx: Context,
        snap: Snapshot,
        keep: Int,
        now: Long = System.currentTimeMillis(),
    ): Result<File> {
        val dir = backupDir(ctx) ?: return Result.failure(IOException("Backup directory unavailable"))
        return saveManualBackupToDir(dir, snap, keep = keep, now = now)
    }

    internal fun saveManualBackupToDir(
        dir: File,
        snap: Snapshot,
        keep: Int,
        now: Long = System.currentTimeMillis(),
    ): Result<File> =
        runCatching {
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("Failed to create backup directory")
            }
            val stamp =
                Instant
                    .ofEpochMilli(now)
                    .atZone(ZoneId.systemDefault())
                    .format(SECOND_STAMP_FORMATTER)
            var target = File(dir, "$MANUAL_PREFIX$stamp$JSON_SUFFIX")
            var suffix = 1
            while (target.exists()) {
                target = File(dir, "$MANUAL_PREFIX$stamp-$suffix$JSON_SUFFIX")
                suffix++
            }
            target.writeText(ExportBundle(exportedAt = now, snapshot = snap).toJson(), Charsets.UTF_8)
            pruneByPrefix(dir, AUTO_PREFIX, keep.coerceAtLeast(1))
            target
        }

    fun savePreRestoreSnapshot(
        ctx: Context,
        snap: Snapshot,
        keep: Int = PRE_RESTORE_KEEP,
        now: Long = System.currentTimeMillis(),
    ): Result<File> {
        val dir = backupDir(ctx) ?: return Result.failure(IOException("Backup directory unavailable"))
        return savePreRestoreSnapshotToDir(dir, snap, keep = keep, now = now)
    }

    internal fun savePreRestoreSnapshotToDir(
        dir: File,
        snap: Snapshot,
        keep: Int = PRE_RESTORE_KEEP,
        now: Long = System.currentTimeMillis(),
    ): Result<File> =
        runCatching {
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("Failed to create backup directory")
            }
            val stamp =
                Instant
                    .ofEpochMilli(now)
                    .atZone(ZoneId.systemDefault())
                    .format(SECOND_STAMP_FORMATTER)
            var target = File(dir, "$PRE_RESTORE_PREFIX$stamp$JSON_SUFFIX")
            var suffix = 1
            while (target.exists()) {
                target = File(dir, "$PRE_RESTORE_PREFIX$stamp-$suffix$JSON_SUFFIX")
                suffix++
            }
            target.writeText(ExportBundle(exportedAt = now, snapshot = snap).toJson(), Charsets.UTF_8)
            pruneByPrefix(dir, PRE_RESTORE_PREFIX, keep.coerceAtLeast(1))
            target
        }

    private fun pruneByPrefix(
        dir: File,
        prefix: String,
        keep: Int,
    ) {
        dir
            .listFiles { f -> f.isFile && f.name.startsWith(prefix) && f.name.endsWith(JSON_SUFFIX) }
            ?.sortedWith(
                compareByDescending<File> { it.lastModified() }
                    .thenByDescending { it.name },
            )?.drop(keep)
            ?.forEach { it.delete() }
    }
}
