package com.itimetable.lab

import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ScrollAndAgendaWeekTest {
    private val monday = LocalDate.of(2026, 11, 23)
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun data(vararg drafts: AgendaDraft): Snapshot {
        val t = Table(id = 1, name = "检查", startDate = monday.toString())
        return Snapshot(
            listOf(t),
            emptyList(),
            t,
            Style(),
            emptyList(),
            emptyList(),
            emptyMap(),
            drafts.mapIndexed { i, d -> AgendaEvent(id = i + 1L, details = d) },
        )
    }

    private fun event(start: String, end: String, date: LocalDate = monday) =
        AgendaDraft(
            title = "讨论",
            startDate = date.toString(),
            endDate = date.toString(),
            startTime = start,
            endTime = end,
        )

    @Test
    fun flingDistanceIsIndependentOfFramePartitions() {
        val v = 3000f
        assertEquals(
            ScrollDynamics.distance(v, .7f),
            ScrollDynamics.distance(v, .2f) +
                ScrollDynamics.distance(ScrollDynamics.velocity(v, .2f), .5f),
            .001f,
        )
        assertTrue(ScrollDynamics.velocity(v, 1f) < v * .02f)
    }

    @Test
    fun rubberBandIsSymmetricBoundedAndIncreasing() {
        assertEquals(
            100f,
            ScrollDynamics.pullForOffset(ScrollDynamics.rubber(100f, 400f), 400f),
            .001f,
        )
        assertEquals(-ScrollDynamics.rubber(100f, 400f), ScrollDynamics.rubber(-100f, 400f), .001f)
        assertTrue(ScrollDynamics.rubber(100f, 400f) in 0f..100f)
        assertTrue(ScrollDynamics.rubber(10000f, 400f) < 400f)
        assertTrue(ScrollDynamics.rubber(200f, 400f) > ScrollDynamics.rubber(100f, 400f))
    }

    @Test
    fun edgeReturnsWithoutCrossingOrRemainingOffset() {
        assertEquals(100f, ScrollDynamics.spring(100f, 0f), .001f)
        assertTrue(ScrollDynamics.spring(100f, .2f) in 0f..100f)
        assertTrue(ScrollDynamics.spring(100f, 1f) < .001f)
    }

    @Test
    fun simultaneousEventsKeepSeparateLanesAndLaterEventsReuseWidth() {
        val p =
            AgendaWeekLayout.plan(
                data(event("09:00", "11:00"), event("10:00", "12:00"), event("15:00", "16:00")),
                monday,
                zone,
            )
        assertEquals(listOf(2, 2, 1), p.blocks.map { it.lanes })
        assertEquals(setOf(0, 1), p.blocks.take(2).map { it.lane }.toSet())
    }

    @Test
    fun midnightAndSundayRemainInTheCorrectColumns() {
        val overnight = event("23:30", "00:30").copy(endDate = monday.plusDays(1).toString())
        val p =
            AgendaWeekLayout.plan(
                data(overnight, event("06:00", "07:00", monday.plusDays(6))),
                monday,
                zone,
            )
        assertEquals(3, p.blocks.size)
        assertEquals(1440, p.blocks.first { it.date == monday }.end)
        assertEquals(0, p.blocks.first { it.date == monday.plusDays(1) }.start)
        assertEquals(0, p.firstHour)
        assertEquals(24, p.lastHour)
    }

    @Test
    fun hiddenRecurringOccurrenceDoesNotHideFutureDates() {
        val d =
            data(event("09:00", "10:00").copy(repeat = "DAILY"))
                .copy(
                    agendaCompletions =
                        listOf(
                            AgendaCompletionRecord(1, monday.toString(), 1, "KEEP", hidden = true)
                        )
                )
        val p = AgendaWeekLayout.plan(d, monday, zone)
        assertEquals(6, p.blocks.size)
        assertTrue(p.blocks.none { it.date == monday })
    }

    @Test
    fun completionAndAllDayRowsPreserveOriginalOccurrenceState() {
        val d =
            data(
                    event("09:00", "10:00").copy(allDay = true),
                    event("11:00", "12:00").copy(allDay = true),
                )
                .copy(
                    agendaCompletions =
                        listOf(AgendaCompletionRecord(1, monday.toString(), 1, "KEEP"))
                )
        val p = AgendaWeekLayout.plan(d, monday, zone)
        assertEquals(2, p.allDayRows)
        assertEquals(2, p.blocks.size)
        assertTrue(p.blocks.first().completed)
    }
}
