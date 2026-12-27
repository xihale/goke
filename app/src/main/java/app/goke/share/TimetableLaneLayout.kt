package app.goke.share

import app.goke.core.recurrence.CourseOccurrence

/** 课表图片与桌面周课表小组件共用的节次索引、重叠分簇与贪心泳道排布器。 */
internal object TimetableLaneLayout {
    internal data class LaneItem(
        val occurrence: CourseOccurrence,
        val colIndex: Int,
        val startRow: Int,
        val endRow: Int,
        val lane: Int,
    )

    internal data class LaneCluster(
        val colIndex: Int,
        val laneCount: Int,
        val items: List<LaneItem>,
    )

    internal fun rowIndexFor(
        rows: List<TimetableImage.PeriodRow>,
        periodIndex: Int,
    ): Int {
        if (rows.isEmpty()) return 0
        val exact = rows.indexOfFirst { it.index == periodIndex }
        if (exact >= 0) return exact
        val firstAtOrAfter = rows.indexOfFirst { it.index >= periodIndex }
        return if (firstAtOrAfter >= 0) firstAtOrAfter else rows.lastIndex
    }

    internal fun computeClusters(
        occs: List<CourseOccurrence>,
        days: List<Int>,
        rows: List<TimetableImage.PeriodRow>,
    ): List<LaneCluster> {
        if (occs.isEmpty() || days.isEmpty() || rows.isEmpty()) return emptyList()
        val dayToCol = days.withIndex().associate { (idx, dow) -> dow to idx }

        data class IndexedOcc(
            val occ: CourseOccurrence,
            val colIndex: Int,
            val startRow: Int,
            val endRow: Int,
        )

        val byCol =
            occs
                .mapNotNull { o ->
                    val colIndex = dayToCol[o.date.dayOfWeek.value] ?: return@mapNotNull null
                    val startRow = rowIndexFor(rows, o.startPeriod)
                    val endRow = rowIndexFor(rows, o.endPeriod).coerceAtLeast(startRow)
                    IndexedOcc(o, colIndex, startRow, endRow)
                }.groupBy { it.colIndex }

        val clusters = mutableListOf<LaneCluster>()
        for ((colIndex, colItems) in byCol) {
            val sorted =
                colItems.sortedWith(
                    compareBy<IndexedOcc> { it.startRow }
                        .thenByDescending { it.endRow }
                        .thenBy { it.occ.course.name }
                        .thenBy { it.occ.course.id },
                )

            var cluster = mutableListOf<IndexedOcc>()
            var clusterMaxEnd = -1

            fun flushCluster() {
                if (cluster.isEmpty()) return
                // 贪心分配泳道：同一簇内不重叠的课程可复用同一泳道，最大化每道可用宽度
                val laneEnds = mutableListOf<Int>()
                val laneItems =
                    cluster.map { item ->
                        val freeLane = laneEnds.indexOfFirst { it < item.startRow }
                        val lane =
                            if (freeLane >= 0) {
                                laneEnds[freeLane] = item.endRow
                                freeLane
                            } else {
                                laneEnds += item.endRow
                                laneEnds.lastIndex
                            }
                        LaneItem(
                            occurrence = item.occ,
                            colIndex = colIndex,
                            startRow = item.startRow,
                            endRow = item.endRow,
                            lane = lane,
                        )
                    }
                clusters +=
                    LaneCluster(
                        colIndex = colIndex,
                        laneCount = laneEnds.size.coerceAtLeast(1),
                        items = laneItems,
                    )
                cluster = mutableListOf()
                clusterMaxEnd = -1
            }

            for (item in sorted) {
                if (cluster.isNotEmpty() && item.startRow > clusterMaxEnd) {
                    flushCluster()
                }
                cluster += item
                clusterMaxEnd = maxOf(clusterMaxEnd, item.endRow)
            }
            flushCluster()
        }
        return clusters
    }
}
