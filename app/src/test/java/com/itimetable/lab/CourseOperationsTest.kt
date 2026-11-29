package com.itimetable.lab

import com.itimetable.lab.domain.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CourseOperationsTest {
    @Test
    fun movingOneDatePreservesEveryOtherOccurrence() {
        val d =
            CourseDraft(
                "数学",
                meetings = mutableListOf(Meeting(day = 1, startWeek = 1, endWeek = 4)),
            )
        val moved =
            CourseOperations.moveDate(
                d,
                "2026-09-07",
                20,
                LocalDate.of(2026, 9, 14),
                LocalDate.of(2026, 9, 16),
            )
        assertFalse(moved.meetings.any { it.day == 1 && Rules.active(it, 2) })
        assertTrue(moved.meetings.any { it.day == 3 && Rules.active(it, 2) })
        assertTrue(moved.meetings.any { it.day == 1 && Rules.active(it, 1) })
        assertTrue(moved.meetings.any { it.day == 1 && Rules.active(it, 3) })
    }

    @Test
    fun movingToExistingOccurrenceDoesNotDuplicate() {
        val d =
            CourseDraft(
                "数学",
                meetings = mutableListOf(Meeting(day = 1, startWeek = 1, endWeek = 4)),
            )
        val moved =
            CourseOperations.moveDate(
                d,
                "2026-09-07",
                20,
                LocalDate.of(2026, 9, 7),
                LocalDate.of(2026, 9, 14),
            )
        assertEquals(1, moved.meetings.size)
        assertEquals(setOf(2, 3, 4), (1..20).filter { Rules.active(moved.meetings[0], it) }.toSet())
    }

    @Test
    fun periodShiftOnlyAffectsCoursesAfterBoundary() {
        val d =
            CourseDraft(
                "实验",
                meetings = mutableListOf(Meeting(startNode = 1), Meeting(startNode = 5)),
            )
        val shifted = CourseOperations.shiftPeriods(d, 2, 1, 12, 20)
        assertEquals(listOf(1, 6), shifted.meetings.map { it.startNode })
        assertEquals(5, d.meetings[1].startNode)
    }

    @Test(expected = IllegalArgumentException::class)
    fun outOfRangeShiftRejected() {
        CourseOperations.shiftPeriods(
            CourseDraft("实验", meetings = mutableListOf(Meeting(startNode = 11, step = 2))),
            1,
            1,
            12,
            20,
        )
    }

    @Test
    fun uniformTimingPreservesDurationsWhenOnlyBreaksChange() {
        val result =
            TimeOperations.normalize(
                listOf("08:00" to "08:45", "09:30" to "10:30"),
                false,
                50,
                true,
                10,
            )
        assertEquals(listOf("08:00" to "08:45", "08:55" to "09:55"), result)
    }

    @Test(expected = IllegalArgumentException::class)
    fun generatedTimesMustNotWrapMidnight() {
        TimeOperations.generate("23:00", 2, 50, 10)
    }
}
