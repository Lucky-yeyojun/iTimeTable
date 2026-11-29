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

    fun plan(
        courses: List<CourseDraft>,
        style: Style,
        nodes: Int,
        week: Int,
        firstDay: Int = 1,
        times: List<Pair<String, String>> = emptyList(),
    ): WeekWidgetPlan {
        val days =
            (if (style.sundayFirst) listOf(7, 1, 2, 3, 4, 5, 6)
                else List(7) { (firstDay - 1 + it) % 7 + 1 })
                .filter { (it != 6 || style.showSat) && (it != 7 || style.showSun) }
        val all = courses.flatMap { c -> c.meetings.map { c to it } }
        val selected =
            all.filter {
                it.second.day in days &&
                    it.second.startNode <= nodes &&
                    ScheduleDisplay.visible(it.second, week, style)
            }
        val placements = mutableListOf<WidgetCoursePlacement>()
        days.forEach { day ->
            val placed = mutableListOf<Meeting>()
            selected
                .filter { it.second.day == day }
                .sortedWith(
                    compareBy<Pair<CourseDraft, Meeting>> { !Rules.active(it.second, week) }
                        .thenByDescending { it.second.level }
                )
                .forEach { (course, meeting) ->
                    if (
                        placed.none {
                            it.startNode < meeting.startNode + meeting.step &&
                                meeting.startNode < it.startNode + it.step
                        }
                    ) {
                        placed += meeting
                        placements += WidgetCoursePlacement(course, meeting, 0, 1)
                    }
                }
        }
        val rows = ScheduleDisplay.rows(nodes, times, all.map { it.second }, week, style).size
        return WeekWidgetPlan(days, rows, placements)
    }
}
