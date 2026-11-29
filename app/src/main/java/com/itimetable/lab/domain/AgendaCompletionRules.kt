package com.itimetable.lab.domain

import java.time.Instant
import java.time.ZoneId

/** Each completion keeps the mode chosen at that moment, independent of later preferences. */
object AgendaCompletionRules {
    const val KEEP = "KEEP"
    const val AUTO = "AUTO"
    const val MODE_KEY = "agenda.completionMode"
    const val RETENTION_KEY = "agenda.completedRetention"

    fun mode(settings: Map<String, String>) = if (settings[MODE_KEY] == AUTO) AUTO else KEEP

    fun retention(settings: Map<String, String>) =
        settings[RETENTION_KEY]?.toIntOrNull()?.takeIf { it in listOf(0, 1, 7, 30) } ?: 30

    fun expired(
        completedAt: Long,
        mode: String,
        deleteAt: Long,
        settings: Map<String, String>,
        now: Instant,
        zone: ZoneId,
    ): Boolean {
        if (mode == AUTO) return deleteAt > 0 && now.toEpochMilli() >= deleteAt
        val days = retention(settings)
        return days > 0 &&
            !now.atZone(zone)
                .toLocalDate()
                .isBefore(
                    Instant.ofEpochMilli(completedAt)
                        .atZone(zone)
                        .toLocalDate()
                        .plusDays(days.toLong())
                )
    }

    fun nextCleanup(now: Instant, zone: ZoneId) =
        now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
}
