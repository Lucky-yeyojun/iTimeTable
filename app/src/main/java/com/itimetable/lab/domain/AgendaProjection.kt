package com.itimetable.lab.domain

import com.itimetable.lab.data.*
import java.time.*

/** Presentation-only courses; never persisted, exported or scheduled as class reminders. */
object AgendaProjection {
    fun courses(data: Snapshot, week: Int): List<FullCourse> {
        if (data.settings["mergeAgendaCourses"] != "true") return emptyList()
        val first = Rules.weekStart(data.table.startDate, week)
        return data.agendaEvents.mapNotNull { event ->
            val meetings =
                (0..6).flatMap { offset ->
                    val date = first.plusDays(offset.toLong())
                    AgendaRules.onDate(event.details, date, ZoneId.systemDefault())
                        .filter { data.completion(event.id, it.start.toLocalDate()) == null }
                        .map { occurrence ->
                            val slots =
                                data.times.indices.filter { index ->
                                    runCatching {
                                            val start =
                                                date
                                                    .atTime(
                                                        LocalTime.parse(data.times[index].first)
                                                    )
                                                    .atZone(ZoneId.systemDefault())
                                            val end =
                                                date
                                                    .atTime(
                                                        LocalTime.parse(data.times[index].second)
                                                    )
                                                    .atZone(ZoneId.systemDefault())
                                            event.details.allDay ||
                                                start < occurrence.end && end > occurrence.start
                                        }
                                        .getOrDefault(false)
                                }
                            val start = slots.firstOrNull()?.plus(1) ?: 1
                            val span = if (slots.isEmpty()) 1 else slots.last() - slots.first() + 1
                            CourseMeeting(
                                courseId = -event.id,
                                meeting =
                                    Meeting(
                                        day = date.dayOfWeek.value,
                                        startNode = start,
                                        step = span,
                                        startWeek = week,
                                        endWeek = week,
                                        room = event.details.location,
                                    ),
                            )
                        }
                }
            if (meetings.isEmpty()) null
            else
                FullCourse(
                    Course(
                        id = -event.id,
                        tableId = data.table.id,
                        name = "日程 · " + event.details.title,
                        color =
                            data.agendaTags.firstOrNull { it.id == event.details.tagId }?.color
                                ?: "#3760E8",
                        note = event.details.note,
                    ),
                    meetings,
                )
        }
    }
}
