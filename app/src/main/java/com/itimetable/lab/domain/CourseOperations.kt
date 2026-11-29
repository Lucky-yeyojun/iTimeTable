package com.itimetable.lab.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

object CourseOperations {
    fun withWeeks(meeting: Meeting, weeks: Collection<Int>): Meeting {
        val selected = weeks.toSortedSet()
        require(selected.isNotEmpty()) { "至少选择一周" }
        val start = selected.first()
        val end = selected.last()
        val type =
            when {
                selected == (start..end).toSet() -> 0
                selected == (start..end).filter { it % 2 == start % 2 }.toSet() ->
                    if (start % 2 == 1) 1 else 2
                else -> -1
            }
        return meeting.copy(
            startWeek = start,
            endWeek = end,
            type = type.coerceAtLeast(0),
            weeks = if (type < 0) selected.joinToString(",") else "",
        )
    }

    fun shiftPeriods(
        draft: CourseDraft,
        after: Int,
        delta: Int,
        nodes: Int,
        maxWeek: Int,
    ): CourseDraft {
        val result =
            draft.copy(
                meetings =
                    draft.meetings
                        .map {
                            if (it.startNode > after) it.copy(startNode = it.startNode + delta)
                            else it.copy()
                        }
                        .toMutableList()
            )
        Rules.validate(result, nodes, maxWeek)
        return result
    }

    fun moveDate(
        draft: CourseDraft,
        start: String,
        maxWeek: Int,
        from: LocalDate,
        to: LocalDate,
    ): CourseDraft {
        require(from != to) { "两个日期不能相同" }
        val sourceWeek = Rules.week(start, from)
        val targetWeek = Rules.week(start, to)
        require(sourceWeek in 1..maxWeek && targetWeek in 1..maxWeek) { "调课日期超出学期范围" }
        val result = mutableListOf<Meeting>()
        var changed = false
        for (m in draft.meetings) {
            if (m.day != from.dayOfWeek.value || !Rules.active(m, sourceWeek)) {
                result += m.copy()
                continue
            }
            changed = true
            val remaining = (1..maxWeek).filter { Rules.active(m, it) && it != sourceWeek }
            if (remaining.isNotEmpty()) result += withWeeks(m, remaining)
            result +=
                m.copy(
                    day = to.dayOfWeek.value,
                    startWeek = targetWeek,
                    endWeek = targetWeek,
                    type = 0,
                    weeks = "",
                )
        }
        if (!changed) return draft.copy(meetings = result)
        val grouped =
            result.groupBy {
                listOf(
                    it.day,
                    it.startNode,
                    it.step,
                    it.room,
                    it.teacher,
                    it.ownTime,
                    it.startTime,
                    it.endTime,
                    it.level,
                )
            }
        return draft.copy(
            meetings =
                grouped.values
                    .map { same ->
                        withWeeks(
                            same.first(),
                            same.flatMap { m -> (1..maxWeek).filter { Rules.active(m, it) } },
                        )
                    }
                    .toMutableList()
        )
    }
}

object TimeOperations {
    private fun plus(start: String, minutes: Int): String {
        val t = LocalTime.parse(start)
        val total = t.hour * 60 + t.minute + minutes
        require(total in 0 until 24 * 60) { "生成的时间超过当天，请调整节数或时长" }
        return "%02d:%02d".format(total / 60, total % 60)
    }

    fun generate(
        start: String,
        count: Int,
        length: Int,
        breakLength: Int,
    ): List<Pair<String, String>> {
        require(count in 1..60 && length > 0 && breakLength >= 0)
        var next = start
        return (0 until count).map { index ->
            val begin = next
            val end = plus(begin, length)
            if (index < count - 1) next = plus(end, breakLength)
            begin to end
        }
    }

    fun normalize(
        times: List<Pair<String, String>>,
        sameLength: Boolean,
        length: Int,
        sameBreak: Boolean,
        breakLength: Int,
        from: Int = 0,
    ): List<Pair<String, String>> {
        val result = times.toMutableList()
        for (i in from until result.size) {
            val original = times[i]
            if (original.first.isBlank()) continue
            val start =
                if (sameBreak && i > from && result[i - 1].second.isNotBlank())
                    plus(result[i - 1].second, breakLength)
                else original.first
            val duration =
                if (sameLength) length
                else
                    ChronoUnit.MINUTES.between(
                            LocalTime.parse(original.first),
                            LocalTime.parse(original.second),
                        )
                        .toInt()
            require(duration > 0) { "下课时间必须晚于上课时间" }
            result[i] = start to plus(start, duration)
        }
        return result
    }
}
