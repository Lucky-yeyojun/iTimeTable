package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class TimePlanningTest {
    private val base =
        TimePlan(
            count = 10,
            courseMinutes = 45,
            morning = 4,
            afternoon = 4,
            lunch = PeriodRest(minutes = 90),
            afternoonRest = PeriodRest(minutes = 60),
        )

    @Test
    fun uniformGapsAndBothRestBoundaries() {
        val times = TimePlanning.generate(base)
        assertEquals("08:00" to "08:45", times[0])
        assertEquals("08:55" to "09:40", times[1])
        assertEquals("11:30", times[3].second)
        assertEquals("13:00", times[4].first)
        assertEquals("17:30", times[8].first)
    }

    @Test
    fun blockGapsRestartAfterLunchAndAfternoonRest() {
        val times =
            TimePlanning.generate(
                base.copy(distinguishBreaks = true, smallMinutes = 5, largeMinutes = 20)
            )
        assertEquals("08:50", times[1].first)
        assertEquals("09:55", times[2].first)
        assertEquals("13:50", times[5].first)
        assertEquals("14:55", times[6].first)
        assertEquals("18:20", times[9].first)
    }

    @Test
    fun absoluteRestEndAnchorsFollowingSection() {
        val times =
            TimePlanning.generate(
                base.copy(
                    lunch = PeriodRest(true, 0, "12:00", "14:00"),
                    afternoonRest = PeriodRest(true, 0, "18:30", "19:00"),
                )
            )
        assertEquals("14:00", times[4].first)
        assertEquals("19:00", times[8].first)
    }

    @Test
    fun noUnusedRestAfterFinalLesson() {
        assertEquals(
            1,
            TimePlanning.generate(
                    base.copy(
                        count = 1,
                        morning = 1,
                        afternoon = 0,
                        lunch = PeriodRest(true, 0, "01:00", "02:00"),
                    )
                )
                .size,
        )
    }

    @Test
    fun zeroGapsAreValid() {
        assertEquals("08:45", TimePlanning.generate(base.copy(unifiedMinutes = 0))[1].first)
    }

    @Test(expected = IllegalArgumentException::class)
    fun overlappingRestIsRejected() {
        TimePlanning.generate(base.copy(lunch = PeriodRest(true, 0, "09:00", "13:00")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun reversedRestIsRejected() {
        TimePlanning.generate(base.copy(lunch = PeriodRest(true, 0, "12:00", "11:00")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun generationCannotWrapMidnight() {
        TimePlanning.generate(base.copy(start = "23:00"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidPartitionIsRejected() {
        TimePlanning.generate(base.copy(morning = 8, afternoon = 8))
    }

    @Test
    fun existingDefaultTimetableIsOnlyReadByInference() {
        val before = Rules.defaultTimes.toList()
        val plan = TimePlanning.infer(before, 50, 20)
        assertEquals(12, plan.count)
        assertEquals(4, plan.morning)
        assertEquals(4, plan.afternoon)
        assertEquals(90, plan.lunch.minutes)
        assertEquals(60, plan.afternoonRest.minutes)
        assertEquals(before, Rules.defaultTimes)
    }
}
