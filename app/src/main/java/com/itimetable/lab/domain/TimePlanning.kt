package com.itimetable.lab.domain

import java.time.LocalTime
import java.time.temporal.ChronoUnit

data class PeriodRest(
    val clock: Boolean = false,
    val minutes: Int = 90,
    val start: String = "12:00",
    val end: String = "13:30",
)

data class TimePlan(
    val start: String = "08:00",
    val count: Int = 12,
    val courseMinutes: Int = 50,
    val distinguishBreaks: Boolean = false,
    val unifiedMinutes: Int = 10,
    val smallMinutes: Int = 10,
    val largeMinutes: Int = 20,
    val blockSize: Int = 2,
    val morning: Int = 4,
    val afternoon: Int = 4,
    val lunch: PeriodRest = PeriodRest(),
    val afternoonRest: PeriodRest = PeriodRest(minutes = 60, start = "17:30", end = "18:30"),
)

object TimePlanning {
    private fun minute(value: String) = LocalTime.parse(value).let { it.hour * 60 + it.minute }

    private fun clock(value: Int): String {
        require(value in 0..1439) { "时间超过当天，请减少节数、课时或休息时长" }
        return "%02d:%02d".format(value / 60, value % 60)
    }

    private fun afterRest(end: Int, rest: PeriodRest, name: String): Int {
        if (!rest.clock) {
            require(rest.minutes in 0..360) { "$name 时长应为 0–360 分钟" }
            return end + rest.minutes
        }
        val start = minute(rest.start)
        val finish = minute(rest.end)
        require(start >= end) { "$name 开始时间早于上一节下课时间" }
        require(finish > start) { "$name 结束时间必须晚于开始时间" }
        return finish
    }

    fun generate(plan: TimePlan): List<Pair<String, String>> {
        require(plan.count in 1..60 && plan.courseMinutes in 1..240) { "节数或单节课时长无效" }
        require(plan.morning in 1..plan.count && plan.afternoon in 0..plan.count - plan.morning) {
            "上午与下午节数不能超过全天节数"
        }
        require(plan.blockSize in 1..6) { "每大节小课数应为 1–6" }
        val gaps =
            if (plan.distinguishBreaks) listOf(plan.smallMinutes, plan.largeMinutes)
            else listOf(plan.unifiedMinutes)
        require(gaps.all { it in 0..180 }) { "课间时长应为 0–180 分钟" }
        var next = minute(plan.start)
        return (1..plan.count).map { n ->
            val begin = clock(next)
            val end = next + plan.courseMinutes
            val pair = begin to clock(end)
            if (n < plan.count) {
                next =
                    when {
                        n == plan.morning -> afterRest(end, plan.lunch, "午休")
                        plan.afternoon > 0 && n == plan.morning + plan.afternoon ->
                            afterRest(end, plan.afternoonRest, "下午休息")
                        else -> {
                            val within =
                                n -
                                    when {
                                        n > plan.morning + plan.afternoon ->
                                            plan.morning + plan.afternoon
                                        n > plan.morning -> plan.morning
                                        else -> 0
                                    }
                            end +
                                if (!plan.distinguishBreaks) plan.unifiedMinutes
                                else if (within % plan.blockSize == 0) plan.largeMinutes
                                else plan.smallMinutes
                        }
                    }
            }
            pair
        }
    }

    /** Opening the editor proposes a plan; existing saved period times are never rewritten. */
    fun infer(times: List<Pair<String, String>>, courseMinutes: Int, maxCount: Int): TimePlan {
        val count =
            (times.indexOfLast { it.first.isNotBlank() && it.second.isNotBlank() } + 1).coerceIn(
                1,
                maxCount,
            )
        fun gap(after: Int) =
            runCatching { minute(times[after].first) - minute(times[after - 1].second) }
                .getOrDefault(10)
        val long = (1 until count).filter { gap(it) > 45 }.take(2)
        val morning = (long.firstOrNull() ?: 4).coerceAtMost(count)
        val afternoon =
            ((long.getOrNull(1) ?: (morning + 4)) - morning).coerceIn(0, count - morning)
        val ordinary =
            (1 until count)
                .filter { it != morning && it != morning + afternoon }
                .map(::gap)
                .filter { it in 0..45 }
        val small = ordinary.minOrNull() ?: 10
        val large = ordinary.maxOrNull() ?: small
        val length =
            runCatching {
                    ChronoUnit.MINUTES.between(
                            LocalTime.parse(times.first().first),
                            LocalTime.parse(times.first().second),
                        )
                        .toInt()
                }
                .getOrDefault(courseMinutes)
                .coerceIn(1, 240)
        return TimePlan(
            start = times.firstOrNull()?.first?.takeIf { it.isNotBlank() } ?: "08:00",
            count = count,
            courseMinutes = length,
            morning = morning,
            afternoon = afternoon,
            distinguishBreaks = small != large,
            unifiedMinutes = small,
            smallMinutes = small,
            largeMinutes = large,
            lunch =
                PeriodRest(minutes = if (morning < count) gap(morning).coerceIn(0, 360) else 90),
            afternoonRest =
                PeriodRest(
                    minutes =
                        if (afternoon > 0 && morning + afternoon < count)
                            gap(morning + afternoon).coerceIn(0, 360)
                        else 60,
                    start = "17:30",
                    end = "18:30",
                ),
        )
    }
}
