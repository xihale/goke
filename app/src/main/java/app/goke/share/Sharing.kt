package app.goke.share

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.goke.R
import app.goke.core.export.BackupArchive
import app.goke.core.export.ExportBundle
import app.goke.core.export.SharedTimetable
import app.goke.core.export.XlsxTimetableWriter
import app.goke.core.importer.CourseCsvImporter
import app.goke.core.importer.IcsWriter
import app.goke.core.model.AttachmentRefs
import app.goke.core.model.Snapshot
import app.goke.data.Attachments
import app.goke.data.Settings
import java.io.BufferedOutputStream
import java.io.File
import java.util.UUID

/** 导出与分享：文件写入缓存目录，经 FileProvider 交给系统分享面板（用户可存到文件、发给他人）。 */
object Sharing {
    const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val MIME_ICS = "text/calendar"
    const val MIME_JSON = "application/json"
    const val MIME_ZIP = "application/zip"
    const val MIME_CSV = "text/csv"
    const val MIME_PNG = "image/png"

    private fun dir(ctx: Context) = File(ctx.cacheDir, "share").apply { mkdirs() }

    fun exportCourseCsvTemplate(ctx: Context): File = File(dir(ctx), CourseCsvImporter.TEMPLATE_FILENAME).also { it.writeBytes(CourseCsvImporter.templateBytes()) }

    internal fun sanitizeFilenamePrefix(displayName: String?): String {
        val cleaned =
            displayName
                ?.trim()
                ?.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
                ?.replace(Regex("\\s+"), " ")
                ?.trim('.', ' ', '_')
                .orEmpty()
        return cleaned.ifBlank { "goke-timetable" }
    }

    fun exportIcs(
        ctx: Context,
        snap: Snapshot,
    ): File = File(dir(ctx), "goke.ics").also { it.writeText(IcsWriter.write(snap.live()), Charsets.UTF_8) }

    fun exportJson(
        ctx: Context,
        snap: Snapshot,
    ): File =
        File(dir(ctx), "goke-backup.json").also {
            it.writeText(ExportBundle(exportedAt = System.currentTimeMillis(), snapshot = snap).toJson(), Charsets.UTF_8)
        }

    /**
     * 导出备份：若快照中的活跃课程或待办引用了本机附件文件，则打包为含 `backup.json` 与 `attachments/` 的 `.zip`；
     * 否则保持轻量级纯 `.json` 备份以兼容旧版客户端。
     */
    fun exportBackupBundle(
        ctx: Context,
        snap: Snapshot,
    ): Pair<File, String> {
        val referenced = AttachmentRefs.referencedFileNames(snap, includeDeleted = false)
        val hasLocalAttachments = referenced.any { Attachments.exists(ctx, it) }
        return if (hasLocalAttachments) {
            val bundle = ExportBundle(exportedAt = System.currentTimeMillis(), snapshot = snap)
            val shareDir = dir(ctx)
            val dest = File(shareDir, "goke-backup.zip")
            val tmp = File(shareDir, ".tmp-goke-backup-${UUID.randomUUID()}.zip")
            try {
                BufferedOutputStream(tmp.outputStream()).use { out ->
                    BackupArchive.writeZip(
                        bundle = bundle,
                        output = out,
                        openAttachment = { fileName -> Attachments.openInputStream(ctx, fileName) },
                        reopenableAttachments = true,
                    )
                }
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                dest to MIME_ZIP
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        } else {
            exportJson(ctx, snap) to MIME_JSON
        }
    }

    fun exportTimetableXlsx(
        ctx: Context,
        snap: Snapshot,
        showTeacher: Boolean = true,
        displayName: String? = null,
        semesterId: String? = null,
    ): File? {
        if (snap.live().resolveSemester(semesterId) == null) return null
        val prefix = sanitizeFilenamePrefix(displayName)
        val bytes = XlsxTimetableWriter.write(snap, includeTeacher = showTeacher, semesterId = semesterId)
        return File(dir(ctx), "$prefix.xlsx").also { it.writeBytes(bytes) }
    }

    fun exportTimetableIcs(
        ctx: Context,
        snap: Snapshot,
        displayName: String? = null,
        semesterId: String? = null,
    ): File? {
        val live = snap.live()
        val sem = live.resolveSemester(semesterId) ?: return null
        val prefix = sanitizeFilenamePrefix(displayName)
        val content = IcsWriter.writeTimetable(sem, live.courses, live.exceptions)
        return File(dir(ctx), "$prefix.ics").also { it.writeText(content, Charsets.UTF_8) }
    }

    fun exportTimetableJson(
        ctx: Context,
        snap: Snapshot,
        displayName: String,
        semesterId: String? = null,
    ): File? {
        if (snap.live().resolveSemester(semesterId) == null) return null
        val prefix = sanitizeFilenamePrefix(displayName)
        val name = displayName.trim()
        val json = SharedTimetable.fromSnapshot(snap, name, semesterId = semesterId).toJson()
        return File(dir(ctx), "$prefix.json").also { it.writeText(json, Charsets.UTF_8) }
    }

    fun exportTimetableImage(
        ctx: Context,
        snap: Snapshot,
        st: Settings,
        week: Int,
        semesterId: String? = null,
    ): File? {
        val bmp = TimetableImage.render(ctx, snap.live(), st, week, semesterId = semesterId) ?: return null
        return File(dir(ctx), "timetable-week$week.png").also { f ->
            f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }
    }

    fun share(
        ctx: Context,
        file: File,
        mime: String,
    ) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, ctx.getString(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    }
}
