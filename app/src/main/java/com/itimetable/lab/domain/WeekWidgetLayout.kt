package com.itimetable.lab.domain

data class WidgetCoursePlacement(
    val course: CourseDraft,
    val meeting: Meeting,
    val lane: Int,
    val lanes: Int,
)

data class WeekWidgetPlan(
    val days: List<Int>,
    val rows: Int,
    val placements: List<WidgetCoursePlacement>,
)

object WeekWidgetLayout {
    fun week(current: Int, offset: Int, maxWeek: Int) =
        (current.coerceIn(1, maxWeek) + offset).coerceIn(1, maxWeek)

    fun plan(courses: List<CourseDraft>, style: Style, nodes: Int, week: Int): WeekWidgetPlan {
        val days =
            (if (style.sundayFirst) listOf(7, 1, 2, 3, 4, 5, 6) else (1..7).toList()).filter {
                (it != 6 || style.showSat) && (it != 7 || style.showSun)
            }
        val selected =
            courses
                .flatMap { c -> c.meetings.map { c to it } }
                .filter { (_, m) ->
                    m.day in days &&
                        m.startNode <= nodes &&
                        (Rules.active(m, week) || style.showOtherWeekCourse)
                }
        val placements = mutableListOf<WidgetCoursePlacement>()
        days.forEach { day ->
            val pending = selected.filter { it.second.day == day }.sortedBy { it.second.startNode }
            val cluster = mutableListOf<Pair<CourseDraft, Meeting>>()
            var clusterEnd = 0
            fun flush() {
                val laneEnds = mutableListOf<Int>()
                val allocated =
                    cluster.map { pair ->
                        val m = pair.second
                        val lane =
                            laneEnds
                                .indexOfFirst { it < m.startNode }
                                .let { if (it < 0) laneEnds.size.also { laneEnds.add(0) } else it }
                        laneEnds[lane] = m.startNode + m.step - 1
                        pair to lane
                    }
                allocated.forEach { (pair, lane) ->
                    placements +=
                        WidgetCoursePlacement(pair.first, pair.second, lane, laneEnds.size)
                }
                cluster.clear()
            }
            pending.forEach { pair ->
                val m = pair.second
                if (cluster.isNotEmpty() && m.startNode > clusterEnd) flush()
                if (cluster.isEmpty()) clusterEnd = 0
                cluster += pair
                clusterEnd = maxOf(clusterEnd, m.startNode + m.step - 1)
            }
            if (cluster.isNotEmpty()) flush()
        }
        val last = selected.maxOfOrNull { it.second.startNode + it.second.step - 1 } ?: 1
        val rows =
            if (style.hideUntimedRows) maxOf(minOf(6, nodes), last).coerceAtMost(nodes) else nodes
        return WeekWidgetPlan(days, rows, placements)
    }
}
