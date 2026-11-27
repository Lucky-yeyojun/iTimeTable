package com.wakeup.lab.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.wakeup.lab.domain.*
import kotlinx.coroutines.flow.first

private val Context.dataStore by preferencesDataStore("settings")

data class Snapshot(
    val tables: List<Table>,
    val timeTables: List<TimeTable>,
    val table: Table,
    val style: Style,
    val times: List<Pair<String, String>>,
    val courses: List<FullCourse>,
    val settings: Map<String, String>,
)

class Repository(val context: Context) {
    val db =
        Room.databaseBuilder(context, LabDatabase::class.java, "wakeup-lab.db")
            .addMigrations(
                object : androidx.room.migration.Migration(1, 2) {
                    override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL(
                            "ALTER TABLE timetables ADD COLUMN sameLen INTEGER NOT NULL DEFAULT 0"
                        )
                        database.execSQL(
                            "ALTER TABLE timetables ADD COLUMN sameBreakLen INTEGER NOT NULL DEFAULT 0"
                        )
                    }
                }
            )
            .build()
    val dao = db.dao()
    val gson = Gson()

    suspend fun settings() =
        context.dataStore.data
            .first()
            .asMap()
            .mapKeys { it.key.name }
            .mapValues { it.value.toString() }

    suspend fun setting(key: String, value: String) {
        context.dataStore.edit { it[stringPreferencesKey(key)] = value }
    }

    suspend fun removeSetting(key: String) {
        context.dataStore.edit { it.remove(stringPreferencesKey(key)) }
    }

    suspend fun removeSettingsWithPrefix(prefix: String) {
        context.dataStore.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith(prefix) }.forEach { prefs.remove(it) }
        }
    }

    suspend fun initialize() {
        db.withTransaction {
            if (dao.timeTables().isEmpty())
                dao.insert(TimeTable(timesJson = encodeTimes(Rules.defaultTimes)))
            if (dao.tables().isEmpty()) dao.insert(Table())
        }
    }

    fun style(table: Table): Style =
        runCatching { gson.fromJson(table.styleJson, Style::class.java) }.getOrNull() ?: Style()

    fun times(timeTable: TimeTable?): List<Pair<String, String>> =
        runCatching {
                gson
                    .fromJson<List<List<String>>>(
                        timeTable?.timesJson,
                        object : TypeToken<List<List<String>>>() {}.type,
                    )
                    .map { it[0] to it[1] }
            }
            .getOrNull() ?: Rules.defaultTimes

    fun encodeTimes(times: List<Pair<String, String>>) =
        gson.toJson(times.map { listOf(it.first, it.second) })

    suspend fun snapshot(): Snapshot {
        initialize()
        val prefs = settings()
        val tables = dao.tables()
        val table = tables.find { it.id == prefs["currentTable"]?.toLongOrNull() } ?: tables.first()
        val timeTables = dao.timeTables()
        return Snapshot(
            tables,
            timeTables,
            table,
            style(table),
            times(timeTables.find { it.id == table.timeTableId }),
            dao.courses(table.id),
            prefs,
        )
    }

    suspend fun saveCourse(table: Table, draft: CourseDraft, id: Long = 0) {
        Rules.validate(draft, table.nodes, table.maxWeek)
        db.withTransaction {
            if (id != 0L) require(dao.courses(table.id).any { it.course.id == id }) { "课程已被删除" }
            val course =
                Course(id, table.id, draft.name.trim(), draft.color, draft.note, draft.credit)
            val savedId =
                if (id == 0L) dao.insert(course)
                else {
                    dao.update(course)
                    dao.deleteMeetings(id)
                    id
                }
            dao.insert(
                draft.meetings.map { CourseMeeting(courseId = savedId, meeting = it.copy()) }
            )
        }
    }

    suspend fun importSchedule(parsed: ParsedSchedule, current: Table?, replace: Boolean): Long {
        Rules.validateSchedule(parsed)
        return db.withTransaction {
            val timeId =
                dao.insert(
                    TimeTable(
                        name = parsed.timeName,
                        timesJson = encodeTimes(parsed.times),
                        courseLen = parsed.courseLen,
                        breakLen = parsed.breakLen,
                        sameLen = parsed.sameLen,
                        sameBreakLen = parsed.sameBreakLen,
                    )
                )
            val id =
                if (replace && current != null) {
                    dao.clearCourses(current.id)
                    dao.update(
                        current.copy(
                            name = parsed.name,
                            startDate = parsed.startDate,
                            maxWeek = parsed.maxWeek,
                            nodes = parsed.nodes,
                            timeTableId = timeId,
                            styleJson = gson.toJson(parsed.style),
                        )
                    )
                    current.id
                } else
                    dao.insert(
                        Table(
                            name = parsed.name,
                            startDate = parsed.startDate,
                            maxWeek = parsed.maxWeek,
                            nodes = parsed.nodes,
                            timeTableId = timeId,
                            styleJson = gson.toJson(parsed.style),
                        )
                    )
            parsed.courses.forEach { d ->
                val cid =
                    dao.insert(
                        Course(
                            tableId = id,
                            name = d.name,
                            color = d.color,
                            note = d.note,
                            credit = d.credit,
                        )
                    )
                dao.insert(d.meetings.map { CourseMeeting(courseId = cid, meeting = it) })
            }
            id
        }
    }

    suspend fun copyTable(source: Table): Long {
        val courses = dao.courses(source.id)
        return db.withTransaction {
            val id = dao.insert(source.copy(id = 0, name = source.name + "（副本）"))
            courses.forEach { c ->
                val cid = dao.insert(c.course.copy(id = 0, tableId = id))
                dao.insert(c.sessions.map { it.copy(id = 0, courseId = cid) })
            }
            id
        }
    }
}
