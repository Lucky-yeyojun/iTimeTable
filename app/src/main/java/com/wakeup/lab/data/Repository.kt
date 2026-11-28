package com.wakeup.lab.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.wakeup.lab.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

class Repository(
    val context: Context,
    databaseName: String = "wakeup-lab.db",
    private val preferences: DataStore<Preferences> = context.dataStore,
) {
    val db =
        Room.databaseBuilder(context, LabDatabase::class.java, databaseName)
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
    private val initialization = Mutex()
    private var initialized = false

    suspend fun settings() =
        preferences.data
            .first()
            .asMap()
            .mapKeys { it.key.name }
            .mapValues { it.value.toString() }

    suspend fun setting(key: String, value: String) {
        preferences.edit { it[stringPreferencesKey(key)] = value }
    }

    suspend fun removeSetting(key: String) {
        preferences.edit { it.remove(stringPreferencesKey(key)) }
    }

    suspend fun removeSettingsWithPrefix(prefix: String) {
        preferences.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith(prefix) }.forEach { prefs.remove(it) }
        }
    }

    suspend fun initialize() {
        initialization.withLock {
            if (initialized) return@withLock
            db.withTransaction {
                if (dao.timeTables().isEmpty())
                    dao.insert(TimeTable(timesJson = encodeTimes(Rules.defaultTimes)))
                if (dao.tables().isEmpty()) dao.insert(Table())
            }
            applyAppearanceUpgrade()
            initialized = true
        }
    }

    private suspend fun applyAppearanceUpgrade() {
        val prefs = settings()
        if (prefs["appearancePresetVersion"] == "140") return
        val changes = dao.tables().mapNotNull { table ->
            val before = style(table)
            val after = before.copy().apply { applyRecommendedCardAppearance() }
            if (before == after) null else Triple(table, before, after)
        }
        val template = runCatching { gson.fromJson(prefs["defaultTable"], Table::class.java) }.getOrNull()
        // Save originals before modifying Room. A retry after interruption keeps the original backup.
        preferences.edit { values ->
            for ((table, before) in changes) {
                val key = stringPreferencesKey("appearanceBefore140.${table.id}")
                if (values[key] == null) values[key] = gson.toJson(before)
            }
            if (template != null) values[stringPreferencesKey("defaultTable")] = gson.toJson(
                template.copy(styleJson = gson.toJson(style(template).apply { applyRecommendedCardAppearance() }))
            )
        }
        db.withTransaction {
            for ((table, _, after) in changes) dao.update(table.copy(styleJson = gson.toJson(after)))
        }
        setting("appearancePresetVersion", "140")
    }

    suspend fun updateStyle(tableId: Long, update: Style.() -> Unit) {
        db.withTransaction {
            val table = dao.table(tableId) ?: error("课表已被删除")
            val latest = style(table).apply(update)
            dao.update(table.copy(styleJson = gson.toJson(latest)))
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
