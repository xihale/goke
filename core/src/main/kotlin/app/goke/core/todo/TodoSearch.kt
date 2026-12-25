package app.goke.core.todo

import app.goke.core.model.Task

/** 待办搜索：`#清单 @标签 !高` 加普通文字，全部条件同时满足才命中。 */
data class TodoQuery(
    val words: List<String>,
    val lists: List<String>,
    val tags: List<String>,
    val priority: Int?,
) {
    val isEmpty: Boolean get() = words.isEmpty() && lists.isEmpty() && tags.isEmpty() && priority == null
}

object TodoSearch {
    fun parse(input: String): TodoQuery {
        val words = mutableListOf<String>()
        val lists = mutableListOf<String>()
        val tags = mutableListOf<String>()
        var priority: Int? = null
        for (raw in input.trim().split(Regex("\\s+"))) {
            if (raw.isEmpty()) continue
            when {
                raw.startsWith("#") && raw.length > 1 -> {
                    lists += raw.substring(1).lowercase()
                }

                raw.startsWith("@") && raw.length > 1 -> {
                    tags += raw.substring(1).lowercase()
                }

                raw.startsWith("!") || raw.startsWith("！") -> {
                    priority =
                        when (raw.substring(1).lowercase()) {
                            "高", "high", "3" -> 3
                            "中", "mid", "2" -> 2
                            "低", "low", "1" -> 1
                            else -> priority
                        }
                }

                else -> {
                    words += raw.lowercase()
                }
            }
        }
        return TodoQuery(words, lists, tags, priority)
    }

    /** [subs] 里有子任务命中也算（父任务连同展开显示）。 */
    fun matches(
        q: TodoQuery,
        task: Task,
        subs: List<Task>,
        listName: String?,
    ): Boolean {
        if (q.isEmpty) return true
        if (q.lists.isNotEmpty() && q.lists.any { listName?.lowercase()?.contains(it) != true }) return false
        if (q.tags.isNotEmpty() && q.tags.any { t -> task.tags.none { it.lowercase().contains(t) } }) return false
        if (q.priority != null && task.priority != q.priority) return false
        return q.words.all { w ->
            task.title.lowercase().contains(w) || task.note.lowercase().contains(w) ||
                subs.any { it.title.lowercase().contains(w) }
        }
    }

    /** 收集所有未删除任务的去重非空标签，按使用次数降序、再按字母升序排列。 */
    fun workspaceTags(tasks: List<Task>): List<String> {
        val counts = LinkedHashMap<String, Int>()
        val display = HashMap<String, String>()
        for (task in tasks) {
            if (task.deletedAt != null) continue
            val seenInTask = HashSet<String>()
            for (raw in task.tags) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                val key = trimmed.lowercase()
                if (!seenInTask.add(key)) continue
                counts[key] = (counts[key] ?: 0) + 1
                display.putIfAbsent(key, trimmed)
            }
        }
        return counts.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { it.key }
                    .thenBy { display.getValue(it.key) },
            ).map { display.getValue(it.key) }
    }

    /** 判断任务是否包含指定标签（去首尾空白且大小写不敏感）。 */
    fun matchesTag(
        task: Task,
        tag: String,
    ): Boolean {
        val normalized = tag.trim()
        if (normalized.isEmpty()) return true
        return task.tags.any { it.trim().equals(normalized, ignoreCase = true) }
    }
}
