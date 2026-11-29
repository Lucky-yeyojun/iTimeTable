package com.itimetable.lab

import com.itimetable.lab.domain.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AgendaCompletionRulesTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val start = LocalDate.of(2026, 11, 20).atTime(23, 50).atZone(zone).toInstant()

    private fun expires(days: Int, now: Instant) =
        AgendaCompletionRules.expired(
            start.toEpochMilli(),
            AgendaCompletionRules.KEEP,
            0,
            mapOf(AgendaCompletionRules.RETENTION_KEY to "$days"),
            now,
            zone,
        )

    @Test
    fun defaultsAndInvalidPreferencesAreSafe() {
        assertEquals(AgendaCompletionRules.KEEP, AgendaCompletionRules.mode(emptyMap()))
        assertEquals(30, AgendaCompletionRules.retention(emptyMap()))
        assertEquals(
            30,
            AgendaCompletionRules.retention(mapOf(AgendaCompletionRules.RETENTION_KEY to "-7")),
        )
        assertEquals(
            AgendaCompletionRules.KEEP,
            AgendaCompletionRules.mode(mapOf(AgendaCompletionRules.MODE_KEY to "unknown")),
        )
    }

    @Test
    fun nextDayRetentionUsesMidnightRatherThanTwentyFourHours() {
        assertFalse(expires(1, start.plusSeconds(599)))
        assertTrue(expires(1, start.plusSeconds(600)))
    }

    @Test
    fun sevenDaysKeepTheEntireSixthCalendarDay() {
        assertFalse(expires(7, LocalDate.of(2026, 11, 26).atTime(23, 59).atZone(zone).toInstant()))
        assertTrue(expires(7, LocalDate.of(2026, 11, 27).atStartOfDay(zone).toInstant()))
    }

    @Test
    fun thirtyDaysHandleMonthAndYearBoundaries() {
        assertFalse(expires(30, LocalDate.of(2026, 12, 19).atTime(23, 59).atZone(zone).toInstant()))
        assertTrue(expires(30, LocalDate.of(2026, 12, 20).atStartOfDay(zone).toInstant()))
    }

    @Test
    fun permanentRetentionNeverExpires() {
        assertFalse(expires(0, start.plusSeconds(315360000)))
    }

    @Test
    fun automaticCompletionKeepsItsOwnDeadlineAfterModeChanges() {
        val prefs =
            mapOf(
                AgendaCompletionRules.MODE_KEY to AgendaCompletionRules.KEEP,
                AgendaCompletionRules.RETENTION_KEY to "0",
            )
        assertFalse(
            AgendaCompletionRules.expired(
                start.toEpochMilli(),
                AgendaCompletionRules.AUTO,
                start.toEpochMilli() + 10000,
                prefs,
                start.plusMillis(9999),
                zone,
            )
        )
        assertTrue(
            AgendaCompletionRules.expired(
                start.toEpochMilli(),
                AgendaCompletionRules.AUTO,
                start.toEpochMilli() + 10000,
                prefs,
                start.plusSeconds(10),
                zone,
            )
        )
    }

    @Test
    fun switchingToAutomaticDoesNotApplyADeadlineToKeptHistory() {
        assertFalse(
            AgendaCompletionRules.expired(
                start.toEpochMilli(),
                AgendaCompletionRules.KEEP,
                0,
                mapOf(AgendaCompletionRules.MODE_KEY to AgendaCompletionRules.AUTO),
                start.plusSeconds(11),
                zone,
            )
        )
    }

    @Test
    fun daylightSavingCleanupFollowsTheNextLocalMidnight() {
        val berlin = ZoneId.of("Europe/Berlin")
        val before = LocalDate.of(2026, 3, 29).atStartOfDay(berlin).toInstant()
        assertEquals(
            23L,
            Duration.between(before, AgendaCompletionRules.nextCleanup(before, berlin)).toHours(),
        )
    }

    @Test
    fun completedRecurringAlarmSkipsOnlyThatOccurrence() {
        val draft =
            AgendaDraft(
                title = "重复",
                startDate = "2026-11-20",
                endDate = "2026-11-20",
                startTime = "09:00",
                endTime = "10:00",
                repeat = "DAILY",
            )
        val today = AgendaRules.occurrence(draft, LocalDate.of(2026, 11, 20), zone)
        val next =
            AgendaRules.nextAlarm(
                draft,
                today.start.toInstant().minusSeconds(60),
                zone,
                setOf(today.start.toInstant().toEpochMilli()),
            )!!
        assertEquals(LocalDate.of(2026, 11, 21), next.start.toLocalDate())
    }
}
