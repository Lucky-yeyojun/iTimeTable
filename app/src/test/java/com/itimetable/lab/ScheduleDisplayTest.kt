package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class ScheduleDisplayTest {
    @Test
    fun defaultLayoutRetainsAllStoredPeriods() {
        assertEquals(
            (1..20).toList(),
            ScheduleDisplay.rows(20, emptyList(), emptyList(), 1, Style()),
        )
    }

    @Test
    fun trimsOnlyTailAndKeepsIntermediateEmptyPeriods() {
        val times = listOf("08:00" to "08:50", "" to "", "10:10" to "11:00")
        val style = Style(hideUntimedRows = true)
        assertEquals((1..3).toList(), ScheduleDisplay.rows(20, times, emptyList(), 1, style))
        assertEquals((1..20).toList(), ScheduleDisplay.rows(20, emptyList(), emptyList(), 1, style))
    }

    @Test
    fun retainsEveryOccupiedPeriodEvenWithoutTimetableClocks() {
        val meetings =
            listOf(
                Meeting(
                    startNode = 15,
                    step = 3,
                    ownTime = true,
                    startTime = "18:00",
                    endTime = "20:00",
                )
            )
        assertEquals(
            (1..17).toList(),
            ScheduleDisplay.rows(20, emptyList(), meetings, 1, Style(hideUntimedRows = true)),
        )
    }

    @Test
    fun inactivePeriodsFollowVisibilityParityAndExplicitWeeks() {
        val meetings =
            listOf(
                Meeting(startNode = 15, step = 1, type = 2),
                Meeting(startNode = 18, step = 1, weeks = "1,3"),
            )
        val style = Style(hideUntimedRows = true, showOtherWeekCourse = false)
        assertEquals((1..18).toList(), ScheduleDisplay.rows(20, emptyList(), meetings, 1, style))
        assertEquals((1..18).toList(), ScheduleDisplay.rows(20, emptyList(), meetings, 2, style))
        assertEquals(
            (1..18).toList(),
            ScheduleDisplay.rows(
                20,
                emptyList(),
                meetings,
                1,
                style.copy(showOtherWeekCourse = true),
            ),
        )
    }

    @Test
    fun backupRoundtripRetainsVisibilityAndOldBackupKeepsDefault() {
        val old = javaClass.getResource("/original-export.itimetable_schedule")!!.readText()
        assertFalse(Transfer.readBackup(old).style.hideUntimedRows)
        val schedule =
            ParsedSchedule(style = Style(hideUntimedRows = true, showOtherWeekCourse = false))
        val restored = Transfer.readBackup(Transfer.backup(schedule))
        assertTrue(restored.style.hideUntimedRows)
        assertFalse(restored.style.showOtherWeekCourse)
        assertEquals(20, restored.nodes)
    }
}
