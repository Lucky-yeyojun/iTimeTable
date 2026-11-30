package com.itimetable.lab.domain

import com.itimetable.lab.data.*
import java.time.*

data class AgendaDayItem(
    val event: AgendaEvent,
    val occurrence: AgendaOccurrence,
    val completed: Boolean,
)

data class AgendaDayPlan(val pending: List<AgendaDayItem>, val completed: List<AgendaDayItem>)

/** Shared occurrence rules for desktop summaries; selection never changes an event's anchor. */
object AgendaDayLayout {
    const val SHOW_COMPLETED = "agendaWidgetShowCompleted"

    fun showCompleted(settings: Map<String, String>) = settings[SHOW_COMPLETED] == "true"

    fun selectedDate(settings: Map<String, String>, id: Int, today: LocalDate): LocalDate =
        runCatching { LocalDate.parse(settings["widget.$id.selectedDate"]) }
            .getOrNull()
            ?.takeIf { it.year in 1900..2200 } ?: today

    fun moveDate(selected: LocalDate, delta: Int, today: LocalDate): String {
        val next =
            if (delta == 0) today
            else
                selected
                    .plusDays(delta.coerceIn(-1, 1).toLong())
                    .coerceIn(LocalDate.of(1900, 1, 1), LocalDate.of(2200, 12, 31))
        return if (next == today) "" else next.toString()
    }

    fun plan(
        data: Snapshot,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AgendaDayPlan {
        val items =
            data.agendaEvents
                .flatMap { event ->
                    AgendaRules.onDate(event.details, date, zone).mapNotNull { occurrence ->
                        val state = data.completion(event.id, occurrence.start.toLocalDate())
                        if (state?.hidden == true) null
                        else AgendaDayItem(event, occurrence, state != null)
                    }
                }
                .sortedWith(
                    compareBy<AgendaDayItem> { !it.event.details.allDay }
                        .thenBy { it.occurrence.start }
                        .thenBy { it.event.id }
                )
        return AgendaDayPlan(items.filter { !it.completed }, items.filter { it.completed })
    }
}
