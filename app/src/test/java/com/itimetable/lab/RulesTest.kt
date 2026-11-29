package com.itimetable.lab

import com.itimetable.lab.domain.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test
    fun semesterMayStartOnWednesday() {
        assertEquals(1, Rules.week("2026-09-09", LocalDate.of(2026, 9, 14)))
        assertEquals(2, Rules.week("2026-09-09", LocalDate.of(2026, 9, 16)))
        assertEquals(LocalDate.of(2026, 9, 14), Rules.courseDate("2026-09-09", 1, 1))
    }

    @Test
    fun semesterWeekRespectsMondayAndBoundary() {
        assertEquals(1, Rules.week("2026-09-07", LocalDate.of(2026, 9, 7)))
        assertEquals(1, Rules.week("2026-09-07", LocalDate.of(2026, 9, 13)))
        assertEquals(2, Rules.week("2026-09-07", LocalDate.of(2026, 9, 14)))
        assertEquals(0, Rules.week("2026-09-07", LocalDate.of(2026, 9, 6)))
    }

    @Test
    fun leapYearBoundary() {
        assertEquals(2, Rules.week("2024-02-26", LocalDate.of(2024, 3, 4)))
    }

    @Test
    fun oddAndEvenWeeks() {
        val odd = Meeting(startWeek = 1, endWeek = 16, type = 1)
        assertTrue(Rules.active(odd, 1))
        assertFalse(Rules.active(odd, 2))
        assertFalse(Rules.active(odd, 17))
        assertTrue(Rules.active(odd.copy(type = 2), 16))
    }

    @Test
    fun irregularWeeksAndChinesePunctuation() {
        assertEquals(setOf(1, 3, 5, 7, 9), Rules.parseWeeks("第1-5周（单）、7、9"))
        assertTrue(Rules.active(Meeting(weeks = "1,3,8"), 8))
        assertFalse(Rules.active(Meeting(weeks = "1,3,8"), 2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun reverseWeekRangeRejected() {
        Rules.parseWeeks("8-2")
    }

    @Test
    fun overlappingWeeksAndNodes() {
        val a = Meeting(startNode = 1, step = 2, type = 1)
        assertTrue(Rules.overlaps(a, Meeting(startNode = 2, step = 2, type = 1), 20))
        assertFalse(Rules.overlaps(a, Meeting(startNode = 2, step = 2, type = 2), 20))
        assertFalse(Rules.overlaps(a, Meeting(day = 2), 20))
        assertFalse(Rules.overlaps(a, Meeting(startNode = 3), 20))
    }

    @Test(expected = IllegalArgumentException::class)
    fun courseOutsideNodesRejected() {
        Rules.validate(
            CourseDraft("测试", meetings = mutableListOf(Meeting(startNode = 20, step = 2))),
            20,
            20,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidCustomTimesRejected() {
        Rules.validate(
            CourseDraft(
                "测试",
                meetings =
                    mutableListOf(Meeting(ownTime = true, startTime = "10:00", endTime = "09:00")),
            ),
            20,
            20,
        )
    }

    @Test
    fun multipleMeetingsAreValid() {
        Rules.validate(
            CourseDraft(
                "大学物理",
                meetings =
                    mutableListOf(
                        Meeting(day = 1),
                        Meeting(
                            day = 4,
                            startNode = 5,
                            step = 3,
                            ownTime = true,
                            startTime = "13:00",
                            endTime = "15:30",
                        ),
                    ),
            ),
            20,
            20,
        )
    }
}
