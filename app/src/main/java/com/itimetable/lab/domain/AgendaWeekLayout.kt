package com.itimetable.lab.domain

import com.itimetable.lab.data.Snapshot
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

data class AgendaBlock(
    val date: LocalDate,
    val title: String,
    val location: String,
    val start: Int,
    val end: Int,
    val allDay: Boolean,
    val color: Int,
    val completed: Boolean,
    val lane: Int = 0,
    val lanes: Int = 1,
)

data class AgendaWeekPlan(
    val monday: LocalDate,
    val blocks: List<AgendaBlock>,
    val firstHour: Int,
    val lastHour: Int,
    val allDayRows: Int,
) {
    val rowCount
        get() = 1 + lastHour - firstHour
}

object AgendaWeekLayout {
    fun plan(
        data: Snapshot,
        monday: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AgendaWeekPlan {
        val blocks =
            (0L..6L).flatMap { day ->
                val date = monday.plusDays(day)
                data.agendaEvents.flatMap { event ->
                    AgendaRules.onDate(event.details, date, zone).mapNotNull { occurrence ->
                        val state = data.completion(event.id, occurrence.start.toLocalDate())
                        if (state?.hidden == true) null
                        else {
                            val d = event.details
                            val color =
                                data.agendaTags.firstOrNull { it.id == d.tagId }?.color ?: "#527CE6"
                            AgendaBlock(
                                date,
                                d.title,
                                d.location,
                                if (occurrence.start.toLocalDate() < date) 0
                                else occurrence.start.toLocalTime().toSecondOfDay() / 60,
                                if (occurrence.end.toLocalDate() > date) 1440
                                else
                                    ceil(occurrence.end.toLocalTime().toSecondOfDay() / 60.0)
                                        .toInt(),
                                d.allDay,
                                runCatching {
                                        (color.removePrefix("#").toLong(16) or 0xff000000L).toInt()
                                    }
                                    .getOrDefault(0xff527ce6.toInt()),
                                state != null,
                            )
                        }
                    }
                }
            }
        val placed = blocks.filter { it.allDay }.toMutableList()
        blocks
            .filter { !it.allDay }
            .groupBy { it.date }
            .values
            .forEach { day ->
                val group = mutableListOf<AgendaBlock>()
                var until = -1
                fun flush() {
                    val ends = mutableListOf<Int>()
                    val lanes =
                        group.map { block ->
                            val free =
                                ends
                                    .indexOfFirst { it <= block.start }
                                    .let { if (it < 0) ends.size else it }
                            if (free == ends.size) ends.add(block.end) else ends[free] = block.end
                            block.copy(lane = free)
                        }
                    placed.addAll(lanes.map { it.copy(lanes = ends.size) })
                    group.clear()
                }
                day.sortedWith(compareBy<AgendaBlock> { it.start }.thenBy { it.end }).forEach {
                    block ->
                    if (block.start >= until && group.isNotEmpty()) flush()
                    group.add(block)
                    until = maxOf(until, block.end)
                }
                flush()
            }
        val timed = blocks.filter { !it.allDay }
        return AgendaWeekPlan(
            monday,
            placed,
            minOf(7, timed.minOfOrNull { it.start / 60 } ?: 7),
            maxOf(22, timed.maxOfOrNull { (it.end + 59) / 60 } ?: 22).coerceAtMost(24),
            maxOf(
                1,
                blocks.filter { it.allDay }.groupingBy { it.date }.eachCount().values.maxOrNull()
                    ?: 1,
            ),
        )
    }
}
