package com.itimetable.lab.data

import androidx.room.*
import com.itimetable.lab.domain.*

@Entity(tableName = "timetables")
data class TimeTable(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "默认时间表",
    val timesJson: String = "",
    val courseLen: Int = 50,
    val breakLen: Int = 10,
    @ColumnInfo(defaultValue = "0") val sameLen: Boolean = false,
    @ColumnInfo(defaultValue = "0") val sameBreakLen: Boolean = false,
    @ColumnInfo(defaultValue = "''") val scheduleJson: String = "",
)

@Entity(tableName = "tables")
data class Table(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "未命名",
    val startDate: String = Rules.monday(java.time.LocalDate.now()).toString(),
    val maxWeek: Int = 20,
    val nodes: Int = 20,
    val timeTableId: Long = 1,
    val styleJson: String = "",
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "courses",
    foreignKeys =
        [
            ForeignKey(
                entity = Table::class,
                parentColumns = ["id"],
                childColumns = ["tableId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
    indices = [Index("tableId")],
)
data class Course(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tableId: Long,
    val name: String,
    val color: String,
    val note: String = "",
    val credit: Double = 0.0,
)

@Entity(
    tableName = "meetings",
    foreignKeys =
        [
            ForeignKey(
                entity = Course::class,
                parentColumns = ["id"],
                childColumns = ["courseId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
    indices = [Index("courseId")],
)
data class CourseMeeting(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val courseId: Long,
    @Embedded val meeting: Meeting,
)

data class FullCourse(
    @Embedded val course: Course,
    @Relation(parentColumn = "id", entityColumn = "courseId") val sessions: List<CourseMeeting>,
) {
    fun draft() =
        CourseDraft(
            course.name,
            course.color,
            course.note,
            course.credit,
            sessions.map { it.meeting.copy() }.toMutableList(),
        )
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM import_batches WHERE tableId=:tableId") suspend fun importBatches(tableId: Long): List<ImportBatch>
    @Query("SELECT * FROM import_batches WHERE id=:id") suspend fun importBatch(id: String): ImportBatch?
    @Query("SELECT n.* FROM import_notes n JOIN courses c ON n.courseId=c.id WHERE c.tableId=:tableId")
    suspend fun importNotes(tableId: Long): List<ImportNote>
    @Query("SELECT * FROM import_notes WHERE courseId=:id") suspend fun importNote(id: Long): ImportNote?
    @Upsert suspend fun putImportBatch(batch: ImportBatch)
    @Upsert suspend fun putImportNote(note: ImportNote)
    @Query("DELETE FROM import_notes WHERE courseId=:id") suspend fun deleteImportNote(id: Long)
    @Query("SELECT * FROM agenda_completions")
    suspend fun agendaCompletions(): List<AgendaCompletionRecord>

    @Query("SELECT * FROM agenda_completions WHERE eventId=:id AND occurrenceDate=:date")
    suspend fun agendaCompletion(id: Long, date: String): AgendaCompletionRecord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCompletion(record: AgendaCompletionRecord)

    @Query("DELETE FROM agenda_completions WHERE eventId=:id AND occurrenceDate=:date")
    suspend fun removeCompletion(id: Long, date: String)

    @Query("DELETE FROM agenda_completions WHERE eventId=:id")
    suspend fun resetCompletions(id: Long)

    @Query("SELECT * FROM agenda_events ORDER BY startDate,startTime,id")
    suspend fun agendaEvents(): List<AgendaEvent>

    @Query("SELECT * FROM agenda_events WHERE id=:id")
    suspend fun agendaEvent(id: Long): AgendaEvent?

    @Query("SELECT * FROM agenda_tags ORDER BY id") suspend fun agendaTags(): List<AgendaTag>

    @Insert suspend fun insert(tag: AgendaTag): Long

    @Insert suspend fun insert(event: AgendaEvent): Long

    @Update suspend fun update(event: AgendaEvent): Int

    @Update suspend fun update(tag: AgendaTag)

    @Query("DELETE FROM agenda_events WHERE id=:id") suspend fun deleteAgendaEvent(id: Long)

    @Query("DELETE FROM agenda_tags WHERE id=:id") suspend fun deleteAgendaTag(id: Long)

    @Query("SELECT * FROM tables ORDER BY sortOrder,id") suspend fun tables(): List<Table>

    @Query("SELECT * FROM tables WHERE id=:id") suspend fun table(id: Long): Table?

    @Query("SELECT * FROM timetables ORDER BY id") suspend fun timeTables(): List<TimeTable>

    @Transaction
    @Query("SELECT * FROM courses WHERE tableId=:tableId ORDER BY id")
    suspend fun courses(tableId: Long): List<FullCourse>

    @Insert suspend fun insert(table: Table): Long

    @Insert suspend fun insert(timeTable: TimeTable): Long

    @Insert suspend fun insert(course: Course): Long

    @Insert suspend fun insert(meetings: List<CourseMeeting>)

    @Update suspend fun update(table: Table)

    @Update suspend fun update(timeTable: TimeTable)

    @Update suspend fun update(course: Course)

    @Query("DELETE FROM meetings WHERE courseId=:id") suspend fun deleteMeetings(id: Long)

    @Query("DELETE FROM courses WHERE id=:id") suspend fun deleteCourse(id: Long)

    @Query("DELETE FROM courses WHERE tableId=:id") suspend fun clearCourses(id: Long)

    @Query("DELETE FROM tables WHERE id=:id") suspend fun deleteTable(id: Long)

    @Query("DELETE FROM timetables WHERE id=:id") suspend fun deleteTimeTable(id: Long)
}

@Database(
    entities =
        [
            Table::class,
            TimeTable::class,
            Course::class,
            CourseMeeting::class,
            AgendaTag::class,
            AgendaEvent::class,
            AgendaCompletionRecord::class,
            ImportBatch::class,
            ImportNote::class,
        ],
    version = 6,
    exportSchema = false,
)
abstract class LabDatabase : RoomDatabase() {
    abstract fun dao(): ScheduleDao
}
