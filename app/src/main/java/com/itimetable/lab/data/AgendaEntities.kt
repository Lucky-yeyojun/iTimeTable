package com.itimetable.lab.data

import androidx.room.*
import com.itimetable.lab.domain.AgendaDraft

@Entity(tableName = "agenda_tags", indices = [Index(value = ["name"], unique = true)])
data class AgendaTag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: String,
)

@Entity(
    tableName = "agenda_events",
    foreignKeys =
        [
            ForeignKey(
                entity = AgendaTag::class,
                parentColumns = ["id"],
                childColumns = ["tagId"],
                onDelete = ForeignKey.SET_NULL,
            )
        ],
    indices = [Index("tagId")],
)
data class AgendaEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @Embedded val details: AgendaDraft,
    val revision: Long = 1,
)

@Entity(
    tableName = "agenda_completions",
    primaryKeys = ["eventId", "occurrenceDate"],
    foreignKeys =
        [
            ForeignKey(
                entity = AgendaEvent::class,
                parentColumns = ["id"],
                childColumns = ["eventId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
    indices = [Index("eventId")],
)
data class AgendaCompletionRecord(
    val eventId: Long,
    val occurrenceDate: String,
    val completedAt: Long,
    val mode: String,
    val deleteAt: Long = 0,
    // A removed recurring occurrence stays excluded without changing the series.
    val hidden: Boolean = false,
)
