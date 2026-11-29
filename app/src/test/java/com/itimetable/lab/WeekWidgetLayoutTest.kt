package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class WeekWidgetLayoutTest {
    @Test
    fun overlappingCoursesUseTheSameTopCardPriorityAsTheApp() {
        val courses =
            listOf(
                CourseDraft(
                    "甲",
                    meetings = mutableListOf(Meeting(day = 1, startNode = 1, step = 3)),
                ),
                CourseDraft(
                    "乙",
                    meetings = mutableListOf(Meeting(day = 1, startNode = 2, step = 1)),
                ),
                CourseDraft(
                    "丙",
                    meetings = mutableListOf(Meeting(day = 1, startNode = 5, step = 1)),
                ),
            )
        val p = WeekWidgetLayout.plan(courses, Style(), 12, 1)
        assertEquals(2, p.placements.size)
        assertEquals(listOf("甲", "丙"), p.placements.map { it.course.name })
        assertTrue(p.placements.all { it.lane == 0 && it.lanes == 1 })
    }

    @Test
    fun weekdayOrderAndWeekendVisibilityAreIndependent() {
        val p =
            WeekWidgetLayout.plan(emptyList(), Style(sundayFirst = true, showSat = false), 12, 1)
        assertEquals(listOf(7, 1, 2, 3, 4, 5), p.days)
    }

    @Test
    fun compactGridKeepsLateCoursesAndMiddleEmptyPeriods() {
        val c = CourseDraft("晚课", meetings = mutableListOf(Meeting(startNode = 10, step = 3)))
        assertEquals(
            12,
            WeekWidgetLayout.plan(listOf(c), Style(hideUntimedRows = true), 20, 1).rows,
        )
        assertEquals(20, WeekWidgetLayout.plan(listOf(c), Style(), 20, 1).rows)
    }

    @Test
    fun inactiveCoursesFollowVisibilityPreference() {
        val c = CourseDraft("单周", meetings = mutableListOf(Meeting(type = 1)))
        assertTrue(
            WeekWidgetLayout.plan(listOf(c), Style(showOtherWeekCourse = false), 12, 2)
                .placements
                .isEmpty()
        )
        assertEquals(1, WeekWidgetLayout.plan(listOf(c), Style(), 12, 2).placements.size)
    }

    @Test
    fun weekNavigationStaysInsideSemester() {
        assertEquals(1, WeekWidgetLayout.week(0, -1, 20))
        assertEquals(20, WeekWidgetLayout.week(25, 1, 20))
        assertEquals(12, WeekWidgetLayout.week(10, 2, 20))
    }

    @Test
    fun semesterFirstWeekdayAndRowExtentMatchAppRules() {
        val style = Style(hideUntimedRows = true)
        val courses =
            listOf(
                CourseDraft(
                    "晚课",
                    meetings = mutableListOf(Meeting(day = 7, startNode = 12, step = 2, type = 1)),
                )
            )
        val plan = WeekWidgetLayout.plan(courses, style, 20, 2, 7, Rules.defaultTimes)
        assertEquals(listOf(7, 1, 2, 3, 4, 5, 6), plan.days)
        assertEquals(
            ScheduleDisplay.rows(20, Rules.defaultTimes, courses.flatMap { it.meetings }, 2, style)
                .size,
            plan.rows,
        )
        assertEquals(1, plan.placements.size)
    }
}
