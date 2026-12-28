package app.goke.core.model

import app.goke.core.change.Change
import app.goke.core.change.ChangeSet

/**
 * 跨 [Course] 与 [Task] 记录的附件引用计数与孤儿文件计算。
 * 删除任何本机或远端附件二进制文件前都应先通过此处校验引用计数，避免误删仍被其他课程时段或待办引用的共享文件。
 */
object AttachmentRefs {
    /** 统计快照中每个安全附件文件名被多少条记录（跨课程与待办）引用。 */
    fun referenceCounts(
        snapshot: Snapshot,
        includeDeleted: Boolean = false,
    ): Map<String, Int> {
        val counts = LinkedHashMap<String, Int>()
        for (course in snapshot.courses) {
            if (!includeDeleted && course.deletedAt != null) continue
            for (att in course.attachments) {
                if (isSafeAttachmentFileName(att.file)) {
                    counts[att.file] = (counts[att.file] ?: 0) + 1
                }
            }
        }
        for (task in snapshot.tasks) {
            if (!includeDeleted && task.deletedAt != null) continue
            for (att in task.attachments) {
                if (isSafeAttachmentFileName(att.file)) {
                    counts[att.file] = (counts[att.file] ?: 0) + 1
                }
            }
        }
        return counts
    }

    /** 返回快照中所有被引用的安全附件文件名集合（跨课程与待办）。 */
    fun referencedFileNames(
        snapshot: Snapshot,
        includeDeleted: Boolean = false,
    ): Set<String> = referenceCounts(snapshot, includeDeleted = includeDeleted).keys

    /** 返回变更集前后记录中所有被引用的安全附件文件名集合，用于保护待撤销步骤中的附件不被提前清理。 */
    fun referencedFileNames(changeSet: ChangeSet?): Set<String> {
        if (changeSet == null || changeSet.isEmpty) return emptySet()
        val out = LinkedHashSet<String>()

        fun collect(record: Record) {
            val atts =
                when (record) {
                    is Course -> record.attachments
                    is Task -> record.attachments
                    else -> emptyList()
                }
            for (att in atts) {
                if (isSafeAttachmentFileName(att.file)) {
                    out.add(att.file)
                }
            }
        }

        for (change in changeSet.changes) {
            when (change) {
                is Change.Add -> {
                    collect(change.after)
                }

                is Change.Modify -> {
                    collect(change.before)
                    collect(change.after)
                }

                is Change.Remove -> {
                    collect(change.before)
                }
            }
        }
        return out
    }

    /** 计算 [storedFiles] 中已不再被任何课程或待办引用（且不在 [extraKeep] 中）的孤儿安全文件名。 */
    fun orphanFileNames(
        storedFiles: Set<String>,
        snapshot: Snapshot,
        extraKeep: Set<String> = emptySet(),
        includeDeleted: Boolean = false,
    ): Set<String> {
        val referenced = referencedFileNames(snapshot, includeDeleted = includeDeleted)
        return storedFiles
            .filterTo(LinkedHashSet()) { file ->
                isSafeAttachmentFileName(file) && file !in referenced && file !in extraKeep
            }
    }
}
