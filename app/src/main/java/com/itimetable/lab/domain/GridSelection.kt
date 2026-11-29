package com.itimetable.lab.domain

data class GridSelection(val day: Int, val start: Int, val end: Int) {
    val span
        get() = end - start + 1
}

object GridSelectionRules {
    fun occupied(day: Int, node: Int, meetings: List<Meeting>) =
        meetings.any { it.day == day && node in it.startNode until it.startNode + it.step }

    fun resize(
        anchor: GridSelection,
        delta: Int,
        nodes: Int,
        meetings: List<Meeting>,
    ): GridSelection {
        val sameDay = meetings.filter { it.day == anchor.day }
        val lower =
            sameDay
                .filter { it.startNode + it.step <= anchor.start }
                .maxOfOrNull { it.startNode + it.step } ?: 1
        val upper =
            sameDay.filter { it.startNode > anchor.end }.minOfOrNull { it.startNode - 1 } ?: nodes
        return anchor.copy(
            start = (anchor.start + minOf(0, delta)).coerceIn(lower, anchor.start),
            end = (anchor.end + maxOf(0, delta)).coerceIn(anchor.end, upper),
        )
    }
}
