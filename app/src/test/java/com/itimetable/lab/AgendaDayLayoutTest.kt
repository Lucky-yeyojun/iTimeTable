package com.itimetable.lab

import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AgendaDayLayoutTest {
    private val date = LocalDate.of(2026, 11, 30)
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun data(vararg drafts: AgendaDraft): Snapshot {
        val t = Table(id = 1, name = "日程", startDate = date.toString())
        return Snapshot(
            listOf(t),
            emptyList(),
            t,
            Style(),
            emptyList(),
            emptyList(),
            emptyMap(),
            drafts.mapIndexed { n, d -> AgendaEvent(n + 1L, d) },
        )
    }

    private fun draft(title: String, start: String = "09:00", end: String = "10:00") =
        AgendaDraft(
            title = title,
            startDate = "$date",
            endDate = "$date",
            startTime = start,
            endTime = end,
        )

    @Test
    fun completedVisibilityDefaultsOffAndRequiresExplicitOptIn() {
        assertFalse(AgendaDayLayout.showCompleted(emptyMap()))
        assertFalse(AgendaDayLayout.showCompleted(mapOf(AgendaDayLayout.SHOW_COMPLETED to "false")))
        assertTrue(AgendaDayLayout.showCompleted(mapOf(AgendaDayLayout.SHOW_COMPLETED to "true")))
    }

    @Test
    fun todayFollowsClockWhileSelectedHistoryStaysOnItsDate() {
        assertEquals(date, AgendaDayLayout.selectedDate(emptyMap(), 1, date))
        assertEquals(
            date.plusDays(1),
            AgendaDayLayout.selectedDate(emptyMap(), 1, date.plusDays(1)),
        )
        assertEquals(
            date,
            AgendaDayLayout.selectedDate(
                mapOf("widget.1.selectedDate" to "$date"),
                1,
                date.plusDays(1),
            ),
        )
        assertEquals(
            date,
            AgendaDayLayout.selectedDate(mapOf("widget.1.selectedDate" to "invalid"), 1, date),
        )
    }

    @Test
    fun navigationReturnsToLiveTodayAndRespectsSupportedRange() {
        assertEquals("", AgendaDayLayout.moveDate(date.minusDays(1), 1, date))
        assertEquals("", AgendaDayLayout.moveDate(date.plusDays(8), 0, date))
        assertEquals("2026-12-01", AgendaDayLayout.moveDate(date, 1, date))
        assertEquals("1900-01-01", AgendaDayLayout.moveDate(LocalDate.of(1900, 1, 1), -1, date))
        assertEquals("2200-12-31", AgendaDayLayout.moveDate(LocalDate.of(2200, 12, 31), 1, date))
    }

    @Test
    fun completionMovesOnlyItsRecurringInstanceAndHiddenRecordsStayAbsent() {
        val d =
            data(draft("重复").copy(repeat = "DAILY"), draft("已移除"), draft("待办", "08:00", "09:00"))
                .copy(
                    agendaCompletions =
                        listOf(
                            AgendaCompletionRecord(1, "$date", 1, "KEEP"),
                            AgendaCompletionRecord(2, "$date", 1, "KEEP", hidden = true),
                        )
                )
        val today = AgendaDayLayout.plan(d, date, zone)
        assertEquals(listOf("待办"), today.pending.map { it.event.details.title })
        assertEquals(listOf("重复"), today.completed.map { it.event.details.title })
        assertEquals(1, AgendaDayLayout.plan(d, date.plusDays(1), zone).pending.size)
        assertTrue(AgendaDayLayout.plan(d, date.plusDays(1), zone).completed.isEmpty())
    }

    @Test
    fun overnightUsesOriginalAnchorAndAllDayComesFirst() {
        val d =
            data(
                    draft("跨夜", "23:00", "01:00").copy(endDate = date.plusDays(1).toString()),
                    draft("全天").copy(allDay = true, endDate = date.plusDays(1).toString()),
                )
                .copy(agendaCompletions = listOf(AgendaCompletionRecord(1, "$date", 1, "KEEP")))
        val p = AgendaDayLayout.plan(d, date.plusDays(1), zone)
        assertEquals("全天", p.pending.single().event.details.title)
        assertEquals(date, p.completed.single().occurrence.start.toLocalDate())
    }
}
