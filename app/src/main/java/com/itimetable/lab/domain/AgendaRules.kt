package com.itimetable.lab.domain

import java.time.*
import java.time.temporal.ChronoUnit

data class AgendaDraft(
    var title: String = "",
    var location: String = "",
    var note: String = "",
    var startDate: String = LocalDate.now().toString(),
    var endDate: String = LocalDate.now().toString(),
    var startTime: String = "09:00",
    var endTime: String = "10:00",
    var allDay: Boolean = false,
    var repeat: String = "NONE",
    var tagId: Long? = null,
    var alarmEnabled: Boolean = false,
    var alarmAdvanceMinutes: Int = 10,
    var alarmMode: String = "VIBRATE",
    var countdownEnabled: Boolean = false,
    var countdownBeforeMinutes: Int = 20,
    var countdownAfterMinutes: Int = 15,
)

data class AgendaOccurrence(val start: ZonedDateTime, val end: ZonedDateTime)

object AgendaRules {
    val repeats = linkedMapOf("NONE" to "永不", "DAILY" to "每天", "WEEKLY" to "每周", "MONTHLY" to "每月", "YEARLY" to "每年")
    val modes = linkedMapOf("VIBRATE" to "仅震动", "RING_VIBRATE" to "响铃+震动", "SILENT" to "静默通知")

    fun newDraft(date: LocalDate, now: LocalTime = LocalTime.now()): AgendaDraft {
        val start = date.atTime(now.withSecond(0).withNano(0))
        val end = start.plusHours(1)
        return AgendaDraft(startDate = date.toString(), endDate = end.toLocalDate().toString(),
            startTime = start.toLocalTime().toString(), endTime = end.toLocalTime().toString())
    }

    fun validate(draft: AgendaDraft) {
        require(draft.title.trim().isNotEmpty()) { "请输入日程名称" }
        require(draft.title.length <= 200 && draft.location.length <= 500 && draft.note.length <= 20000) { "日程内容过长" }
        val start = LocalDate.parse(draft.startDate)
        val end = LocalDate.parse(draft.endDate)
        require(start.year in 1900..2200 && end.year in 1900..2200) { "日期须在 1900–2200 年之间" }
        require(!end.isBefore(start)) { "结束日期不能早于开始日期" }
        val first = LocalTime.parse(draft.startTime)
        val last = LocalTime.parse(draft.endTime)
        require(draft.allDay || end.atTime(last).isAfter(start.atTime(first))) { "结束时间必须晚于开始时间" }
        require(draft.repeat in repeats && draft.alarmMode in modes) { "提醒或重复设置无效" }
        require(draft.alarmAdvanceMinutes in 0..1440 && draft.countdownBeforeMinutes in 0..1440 && draft.countdownAfterMinutes in 0..1440) { "提醒时间应在 0–1440 分钟之间" }
    }

    fun occurrence(draft: AgendaDraft, anchor: LocalDate, zone: ZoneId): AgendaOccurrence {
        val startDay = LocalDate.parse(draft.startDate)
        val days = ChronoUnit.DAYS.between(startDay, LocalDate.parse(draft.endDate))
        val start = anchor.atTime(if (draft.allDay) LocalTime.MIDNIGHT else LocalTime.parse(draft.startTime)).atZone(zone)
        var end = if (draft.allDay) anchor.plusDays(days + 1).atStartOfDay(zone)
            else anchor.plusDays(days).atTime(LocalTime.parse(draft.endTime)).atZone(zone)
        if (!end.isAfter(start)) end = start.plus(Duration.between(startDay.atTime(LocalTime.parse(draft.startTime)), LocalDate.parse(draft.endDate).atTime(LocalTime.parse(draft.endTime))))
        return AgendaOccurrence(start, end)
    }

    private fun anchors(draft: AgendaDraft, from: LocalDate): Sequence<LocalDate> {
        val base = LocalDate.parse(draft.startDate)
        val days = ChronoUnit.DAYS.between(base, from).coerceAtLeast(0)
        val initial = when (draft.repeat) {
            "DAILY" -> days
            "WEEKLY" -> days / 7
            "MONTHLY" -> ChronoUnit.MONTHS.between(YearMonth.from(base), YearMonth.from(from)).coerceAtLeast(0)
            "YEARLY" -> (from.year - base.year).coerceAtLeast(0).toLong()
            else -> 0L
        }
        return generateSequence(initial) { if (draft.repeat == "NONE") null else it + 1 }.map { n ->
            when (draft.repeat) {
                "DAILY" -> base.plusDays(n)
                "WEEKLY" -> base.plusWeeks(n)
                "MONTHLY" -> base.plusMonths(n)
                "YEARLY" -> base.plusYears(n)
                else -> base
            }
        }.dropWhile { it.isBefore(from) }
    }

    fun next(draft: AgendaDraft, notBefore: Instant, zone: ZoneId): AgendaOccurrence? =
        anchors(draft, notBefore.atZone(zone).toLocalDate()).take(3)
            .map { occurrence(draft, it, zone) }.firstOrNull { !it.start.toInstant().isBefore(notBefore) }

    fun onDate(draft: AgendaDraft, date: LocalDate, zone: ZoneId): List<AgendaOccurrence> {
        val durationDays = ChronoUnit.DAYS.between(LocalDate.parse(draft.startDate), LocalDate.parse(draft.endDate))
        val from = date.atStartOfDay(zone).toInstant()
        val until = date.plusDays(1).atStartOfDay(zone).toInstant()
        return anchors(draft, date.minusDays(durationDays + 1)).takeWhile { !it.isAfter(date) }
            .map { occurrence(draft, it, zone) }.filter { it.start.toInstant() < until && it.end.toInstant() > from }.toList()
    }

    fun nextAlarm(draft: AgendaDraft, now: Instant, zone: ZoneId, delivered:Set<Long> = emptySet()): AgendaOccurrence? {
        var candidate=onDate(draft,now.atZone(zone).toLocalDate(),zone).lastOrNull {
            now>=it.start.toInstant() && now<minOf(it.start.plusMinutes(5).toInstant(),it.end.toInstant())
        } ?: next(draft,now,zone)
        while(candidate!=null && candidate.start.toInstant().toEpochMilli() in delivered)
            candidate=next(draft,candidate.start.toInstant().plusMillis(1),zone)
        return candidate
    }

    /** First active or upcoming countdown; the system chronometer owns second-by-second drawing. */
    fun countdown(draft: AgendaDraft, now: Instant, zone: ZoneId): AgendaOccurrence? =
        next(draft, now.minusSeconds(draft.countdownAfterMinutes * 60L).plusMillis(1), zone)

    fun countdownVisible(draft: AgendaDraft, occurrence: AgendaOccurrence, now: Instant) =
        draft.countdownEnabled && now >= occurrence.start.toInstant().minusSeconds(draft.countdownBeforeMinutes * 60L) &&
            now < occurrence.start.toInstant().plusSeconds(draft.countdownAfterMinutes * 60L)
}
