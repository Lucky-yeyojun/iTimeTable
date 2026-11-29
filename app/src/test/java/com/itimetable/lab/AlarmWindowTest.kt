package com.itimetable.lab
import com.itimetable.lab.domain.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test
class AlarmWindowTest {
 private val zone=ZoneId.of("Asia/Shanghai")
 private val d=AgendaDraft(title="会议",startDate="2026-11-28",endDate="2026-11-28",startTime="20:00",endTime="21:00",alarmEnabled=true,alarmAdvanceMinutes=20)
 @Test fun savingWithinAdvanceWindowDoesNotSkipUpcomingEvent(){val now=ZonedDateTime.of(2026,11,28,19,55,0,0,zone).toInstant();assertEquals(LocalTime.of(20,0),AgendaRules.nextAlarm(d,now,zone)!!.start.toLocalTime())}
 @Test fun expiredNonRepeatingEventIsNotReplayed(){val now=ZonedDateTime.of(2026,11,28,21,1,0,0,zone).toInstant();assertNull(AgendaRules.nextAlarm(d,now,zone))}
 @Test fun repeatingEventMovesToNextOccurrenceAfterStart(){val now=ZonedDateTime.of(2026,11,28,21,1,0,0,zone).toInstant();assertEquals(LocalDate.of(2026,11,29),AgendaRules.nextAlarm(d.copy(repeat="DAILY"),now,zone)!!.start.toLocalDate())}
 @Test fun justStartedDefaultMinuteGetsOneCatchUpOpportunity(){val now=ZonedDateTime.of(2026,11,28,20,2,0,0,zone).toInstant();assertEquals(LocalTime.of(20,0),AgendaRules.nextAlarm(d,now,zone)!!.start.toLocalTime())}
 @Test fun catchUpDoesNotPlayStaleAlarmAfterFiveMinutes(){val now=ZonedDateTime.of(2026,11,28,20,5,0,0,zone).toInstant();assertNull(AgendaRules.nextAlarm(d,now,zone))}
 @Test fun endedShortEventDoesNotRingDuringCatchUpGrace(){val now=ZonedDateTime.of(2026,11,28,20,2,0,0,zone).toInstant();assertNull(AgendaRules.nextAlarm(d.copy(endTime="20:01"),now,zone))}
}
