package com.itimetable.lab

import com.itimetable.lab.domain.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AgendaRulesTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun draft() = AgendaDraft(title = "取件", startDate = "2026-11-28", endDate = "2026-11-28", startTime = "20:00", endTime = "21:00")

    @Test fun newLateNightEventMovesEndToFollowingDay() {
        val d = AgendaRules.newDraft(LocalDate.of(2026,11,28), LocalTime.of(23,45))
        assertEquals("2026-11-29", d.endDate)
        assertEquals("00:45", d.endTime)
    }
    @Test fun timedEventsRequirePositiveSpanWhileAllDayIncludesEndDate() {
        val d = draft().apply { endTime = "19:00" }
        assertThrows(IllegalArgumentException::class.java) { AgendaRules.validate(d) }
        d.allDay = true; AgendaRules.validate(d)
        val o = AgendaRules.occurrence(d, LocalDate.parse(d.startDate), zone)
        assertEquals(LocalDate.of(2026,11,29), o.end.toLocalDate())
        assertTrue(AgendaRules.onDate(d, LocalDate.of(2026,11,29), zone).isEmpty())
    }
    @Test fun multiDayEventsAppearOnEveryCoveredDayWithoutLeakingPastEnd() {
        val d = draft().apply { endDate = "2026-12-02" }
        assertEquals(1, AgendaRules.onDate(d, LocalDate.of(2026,11,30), zone).size)
        assertEquals(1, AgendaRules.onDate(d, LocalDate.of(2026,12,2), zone).size)
        assertTrue(AgendaRules.onDate(d, LocalDate.of(2026,12,3), zone).isEmpty())
    }
    @Test fun monthlyRepeatKeepsOriginalMonthEndAnchor() {
        val d = draft().apply { startDate = "2026-01-31"; endDate = startDate; repeat = "MONTHLY" }
        assertEquals(1, AgendaRules.onDate(d, LocalDate.of(2026,2,28), zone).size)
        assertEquals(1, AgendaRules.onDate(d, LocalDate.of(2026,3,31), zone).size)
        assertTrue(AgendaRules.onDate(d, LocalDate.of(2026,3,28), zone).isEmpty())
    }
    @Test fun annualLeapDayReturnsToLeapDay() {
        val d = draft().apply { startDate = "2024-02-29"; endDate = startDate; repeat = "YEARLY" }
        assertEquals(1, AgendaRules.onDate(d, LocalDate.of(2025,2,28), zone).size)
        assertEquals(1, AgendaRules.onDate(d, LocalDate.of(2028,2,29), zone).size)
    }
    @Test fun nextAlarmHandlesAdvanceAcrossMidnightAndSkipsConsumedFire() {
        val d = draft().apply { startTime = "00:10"; endTime = "01:00"; repeat = "DAILY"; alarmAdvanceMinutes = 30 }
        val now = ZonedDateTime.of(2026,11,28,23,39,0,0,zone).toInstant()
        assertEquals(LocalDate.of(2026,11,29), AgendaRules.nextAlarm(d,now,zone)!!.start.toLocalDate())
        assertEquals(LocalDate.of(2026,11,30), AgendaRules.nextAlarm(d,now.plusSeconds(61),zone,setOf(AgendaRules.nextAlarm(d,now,zone)!!.start.toInstant().toEpochMilli()))!!.start.toLocalDate())
    }
    @Test fun countdownStartsAtLeadBoundaryAndEndsAtExpiryBoundary() {
        val d = draft().apply { countdownEnabled = true; countdownBeforeMinutes = 20; countdownAfterMinutes = 15 }
        val o = AgendaRules.occurrence(d,LocalDate.parse(d.startDate),zone)
        val start = o.start.toInstant()
        assertFalse(AgendaRules.countdownVisible(d,o,start.minusSeconds(1201)))
        assertTrue(AgendaRules.countdownVisible(d,o,start.minusSeconds(1200)))
        assertTrue(AgendaRules.countdownVisible(d,o,start.plusSeconds(899)))
        assertFalse(AgendaRules.countdownVisible(d,o,start.plusSeconds(900)))
    }
    @Test fun disabledCountdownDoesNotBecomeVisibleWhenAlarmIsEnabled() {
        val d = draft().apply { alarmEnabled = true; countdownEnabled = false }
        val o = AgendaRules.occurrence(d,LocalDate.parse(d.startDate),zone)
        assertFalse(AgendaRules.countdownVisible(d,o,o.start.toInstant()))
    }
    @Test fun zeroAfterDurationNeverShowsExpiredCountdown() {
        val d = draft().apply { countdownEnabled = true; countdownAfterMinutes = 0 }
        val start = AgendaRules.occurrence(d, LocalDate.parse(d.startDate),zone).start.toInstant()
        assertFalse(AgendaRules.countdownVisible(d,AgendaRules.occurrence(d,LocalDate.parse(d.startDate),zone),start))
        assertNull(AgendaRules.countdown(d,start,zone))
    }
    @Test fun recurrencePreservesWallClockAcrossDaylightSaving() {
        val ny = ZoneId.of("America/New_York")
        val d = draft().apply { startDate = "2026-03-01"; endDate = startDate; startTime = "09:00"; endTime = "10:00"; repeat = "WEEKLY" }
        val o = AgendaRules.onDate(d,LocalDate.of(2026,3,8),ny).single()
        assertEquals(LocalTime.of(9,0), o.start.toLocalTime())
        assertEquals(ZoneOffset.ofHours(-4), o.start.offset)
    }
    @Test fun daylightSavingGapStillProducesPositiveEventDuration() {
        val ny = ZoneId.of("America/New_York")
        val d = draft().apply { startDate = "2026-03-08"; endDate = startDate; startTime = "02:30"; endTime = "03:00" }
        val o = AgendaRules.occurrence(d,LocalDate.parse(d.startDate),ny)
        assertTrue(o.end.toInstant() > o.start.toInstant())
    }
    @Test fun invalidModeOrExcessiveAdvanceCannotBePersisted() {
        assertThrows(IllegalArgumentException::class.java) { AgendaRules.validate(draft().apply { alarmMode = "UNKNOWN" }) }
        assertThrows(IllegalArgumentException::class.java) { AgendaRules.validate(draft().apply { alarmAdvanceMinutes = 1441 }) }
    }
}
