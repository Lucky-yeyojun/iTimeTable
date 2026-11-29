package com.itimetable.lab.domain

/** Display filtering never changes stored period numbers, meetings or timetable values. */
object ScheduleDisplay {
    fun visible(meeting: Meeting, week: Int, style: Style) =
        Rules.active(meeting, week) || style.showOtherWeekCourse

    fun rows(
        nodes: Int,
        times: List<Pair<String, String>>,
        meetings: List<Meeting>,
        week: Int,
        style: Style,
    ): List<Int> {
        val all = (1..nodes).toList()
        if (!style.hideUntimedRows) return all
        val lastCourse = meetings.maxOfOrNull { it.startNode + it.step - 1 }
        val lastClock = times.indexOfLast { it.first.isNotBlank() && it.second.isNotBlank() } + 1
        val end = (lastCourse ?: lastClock.takeIf { it > 0 } ?: nodes).coerceIn(1, nodes)
        return (1..end).toList()
    }
}
