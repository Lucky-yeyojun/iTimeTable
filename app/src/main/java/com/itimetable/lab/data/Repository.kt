package com.itimetable.lab.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.itimetable.lab.domain.*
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
    val agendaEvents: List<AgendaEvent> = emptyList(),
    val agendaTags: List<AgendaTag> = emptyList(),
    val agendaCompletions: List<AgendaCompletionRecord> = emptyList(),
    val importBatches: List<ImportBatch> = emptyList(),
    val importNotes: List<ImportNote> = emptyList(),
) {
    private val completionIndex by lazy {
        agendaCompletions.associateBy { it.eventId to it.occurrenceDate }
    }

    fun completion(id: Long, date: java.time.LocalDate) = completionIndex[id to date.toString()]
}

class Repository(
    val context: Context,
    databaseName: String = compatibilityDatabaseName(),
    private val preferences: DataStore<Preferences> = context.dataStore,
) {
    val db =
        Room.databaseBuilder(context, LabDatabase::class.java, databaseName)
            .addMigrations(
                object : androidx.room.migration.Migration(5, 6) {
                    override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL("CREATE TABLE IF NOT EXISTS import_batches (id TEXT NOT NULL PRIMARY KEY, tableId INTEGER NOT NULL, previousTableId INTEGER NOT NULL, mondayConfirmed INTEGER NOT NULL, fingerprint TEXT NOT NULL, createdAt INTEGER NOT NULL, sourceJson TEXT NOT NULL DEFAULT '', FOREIGN KEY(tableId) REFERENCES tables(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        database.execSQL("CREATE INDEX IF NOT EXISTS index_import_batches_tableId ON import_batches(tableId)")
                        database.execSQL("CREATE TABLE IF NOT EXISTS import_notes (courseId INTEGER NOT NULL PRIMARY KEY, batchId TEXT NOT NULL, payload TEXT NOT NULL, FOREIGN KEY(courseId) REFERENCES courses(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(batchId) REFERENCES import_batches(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        database.execSQL("CREATE INDEX IF NOT EXISTS index_import_notes_batchId ON import_notes(batchId)")
                    }
                },
                object : androidx.room.migration.Migration(1, 2) {
                    override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL(
                            "ALTER TABLE timetables ADD COLUMN sameLen INTEGER NOT NULL DEFAULT 0"
                        )
                        database.execSQL(
                            "ALTER TABLE timetables ADD COLUMN sameBreakLen INTEGER NOT NULL DEFAULT 0"
                        )
                    }
                },
                object : androidx.room.migration.Migration(2, 3) {
                    override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL(
                            "CREATE TABLE IF NOT EXISTS agenda_tags (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, color TEXT NOT NULL)"
                        )
                        database.execSQL(
                            "CREATE UNIQUE INDEX IF NOT EXISTS index_agenda_tags_name ON agenda_tags(name)"
                        )
                        database.execSQL(
                            "CREATE TABLE IF NOT EXISTS agenda_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, location TEXT NOT NULL, note TEXT NOT NULL, startDate TEXT NOT NULL, endDate TEXT NOT NULL, startTime TEXT NOT NULL, endTime TEXT NOT NULL, allDay INTEGER NOT NULL, repeat TEXT NOT NULL, tagId INTEGER, alarmEnabled INTEGER NOT NULL, alarmAdvanceMinutes INTEGER NOT NULL, alarmMode TEXT NOT NULL, countdownEnabled INTEGER NOT NULL, countdownBeforeMinutes INTEGER NOT NULL, countdownAfterMinutes INTEGER NOT NULL, revision INTEGER NOT NULL, FOREIGN KEY(tagId) REFERENCES agenda_tags(id) ON UPDATE NO ACTION ON DELETE SET NULL)"
                        )
                        database.execSQL(
                            "CREATE INDEX IF NOT EXISTS index_agenda_events_tagId ON agenda_events(tagId)"
                        )
                    }
                },
                object : androidx.room.migration.Migration(4, 5) {
                    override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL(
                            "ALTER TABLE timetables ADD COLUMN scheduleJson TEXT NOT NULL DEFAULT ''"
                        )
                    }
                },
                object : androidx.room.migration.Migration(3, 4) {
                    override fun migrate(database: androidx.sqlite.db.SupportSQLiteDatabase) {
                        database.execSQL(
                            "CREATE TABLE IF NOT EXISTS agenda_completions (eventId INTEGER NOT NULL, occurrenceDate TEXT NOT NULL, completedAt INTEGER NOT NULL, mode TEXT NOT NULL, deleteAt INTEGER NOT NULL, hidden INTEGER NOT NULL, PRIMARY KEY(eventId, occurrenceDate), FOREIGN KEY(eventId) REFERENCES agenda_events(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
                        )
                        database.execSQL(
                            "CREATE INDEX IF NOT EXISTS index_agenda_completions_eventId ON agenda_completions(eventId)"
                        )
                    }
                },
            )
            .build()
    val dao = db.dao()
    val gson = Gson()
    private val initialization = Mutex()
    private var initialized = false

    suspend fun settings() =
        preferences.data.first().asMap().mapKeys { it.key.name }.mapValues { it.value.toString() }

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
                if (dao.agendaTags().isEmpty())
                    dao.insert(AgendaTag(name = "其他", color = "#3760E8"))
            }
            applyAppearanceUpgrade()
            migrateAgendaCompletions()
            initialized = true
        }
    }

    private suspend fun applyAppearanceUpgrade() {
        val prefs = settings()
        if (prefs["appearancePresetVersion"] == "140") return
        val changes =
            dao.tables().mapNotNull { table ->
                val before = style(table)
                val after = before.copy().apply { applyRecommendedCardAppearance() }
                if (before == after) null else Triple(table, before, after)
            }
        val template =
            runCatching { gson.fromJson(prefs["defaultTable"], Table::class.java) }.getOrNull()
        // Save originals before modifying Room. A retry after interruption keeps the original
        // backup.
        preferences.edit { values ->
            for ((table, before) in changes) {
                val key = stringPreferencesKey("appearanceBefore140.${table.id}")
                if (values[key] == null) values[key] = gson.toJson(before)
            }
            if (template != null)
                values[stringPreferencesKey("defaultTable")] =
                    gson.toJson(
                        template.copy(
                            styleJson =
                                gson.toJson(
                                    style(template).apply { applyRecommendedCardAppearance() }
                                )
                        )
                    )
        }
        db.withTransaction {
            for ((table, _, after) in changes) dao.update(
                table.copy(styleJson = gson.toJson(after))
            )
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
            dao.agendaEvents(),
            dao.agendaTags(),
            dao.agendaCompletions(),
            dao.importBatches(table.id),
            dao.importNotes(table.id),
        )
    }

    suspend fun saveAgenda(draft: AgendaDraft, id: Long = 0): Long {
        AgendaRules.validate(draft)
        return db.withTransaction {
            val previous = if (id == 0L) null else dao.agendaEvent(id) ?: error("日程已被删除")
            previous?.details?.let { old ->
                if (
                    listOf(
                        old.startDate,
                        old.endDate,
                        old.startTime,
                        old.endTime,
                        old.repeat,
                        old.allDay.toString(),
                    ) !=
                        listOf(
                            draft.startDate,
                            draft.endDate,
                            draft.startTime,
                            draft.endTime,
                            draft.repeat,
                            draft.allDay.toString(),
                        )
                )
                    dao.resetCompletions(id)
            }
            val item =
                AgendaEvent(
                    id,
                    draft.copy(title = draft.title.trim(), location = draft.location.trim()),
                    (previous?.revision ?: 0) + 1,
                )
            if (id == 0L) dao.insert(item)
            else {
                check(dao.update(item) == 1)
                id
            }
        }
    }

    private suspend fun migrateAgendaCompletions() {
        val legacy = settings().filterKeys { it.startsWith("agendaDone.") }
        if (legacy.isEmpty()) return
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        db.withTransaction {
            legacy.forEach { (key, value) ->
                val id = key.substringAfter('.').toLongOrNull() ?: return@forEach
                val due = value.toLongOrNull() ?: return@forEach
                val event = dao.agendaEvent(id) ?: return@forEach
                val date =
                    AgendaRules.onDate(event.details, today, zone)
                        .firstOrNull()
                        ?.start
                        ?.toLocalDate() ?: java.time.LocalDate.parse(event.details.startDate)
                if (dao.agendaCompletion(id, date.toString()) == null)
                    dao.putCompletion(
                        AgendaCompletionRecord(
                            id,
                            date.toString(),
                            (due - 10000).coerceAtLeast(0),
                            AgendaCompletionRules.AUTO,
                            due,
                        )
                    )
            }
        }
        preferences.edit { prefs -> legacy.keys.forEach { prefs.remove(stringPreferencesKey(it)) } }
    }

    suspend fun setAgendaCompleted(
        id: Long,
        date: java.time.LocalDate,
        completed: Boolean,
        now: java.time.Instant = java.time.Instant.now(),
    ): AgendaCompletionRecord? {
        initialize()
        val mode = AgendaCompletionRules.mode(settings())
        return db.withTransaction {
            val event = dao.agendaEvent(id) ?: return@withTransaction null
            val old = dao.agendaCompletion(id, date.toString())
            if (!completed) {
                if (old?.hidden != true) dao.removeCompletion(id, date.toString())
                return@withTransaction null
            }
            if (old != null) return@withTransaction old
            require(
                AgendaRules.onDate(event.details, date, java.time.ZoneId.systemDefault()).any {
                    it.start.toLocalDate() == date
                }
            ) {
                "日程实例已变更"
            }
            val record =
                AgendaCompletionRecord(
                    id,
                    date.toString(),
                    now.toEpochMilli(),
                    mode,
                    if (mode == AgendaCompletionRules.AUTO) now.toEpochMilli() + 10000 else 0,
                )
            dao.putCompletion(record)
            record
        }
    }

    suspend fun removeAgendaOccurrence(id: Long, date: java.time.LocalDate) =
        db.withTransaction {
            val event = dao.agendaEvent(id) ?: return@withTransaction
            if (event.details.repeat == "NONE") dao.deleteAgendaEvent(id)
            else {
                val old =
                    dao.agendaCompletion(id, date.toString())
                        ?: AgendaCompletionRecord(
                            id,
                            date.toString(),
                            System.currentTimeMillis(),
                            AgendaCompletionRules.KEEP,
                        )
                dao.putCompletion(old.copy(hidden = true, deleteAt = 0))
            }
        }

    suspend fun cleanupAgenda(now: java.time.Instant = java.time.Instant.now()): Int {
        val prefs = settings()
        return db.withTransaction {
            val expired =
                dao.agendaCompletions().filter {
                    !it.hidden &&
                        AgendaCompletionRules.expired(
                            it.completedAt,
                            it.mode,
                            it.deleteAt,
                            prefs,
                            now,
                            java.time.ZoneId.systemDefault(),
                        )
                }
            expired.forEach {
                removeAgendaOccurrence(it.eventId, java.time.LocalDate.parse(it.occurrenceDate))
            }
            expired.size
        }
    }

    suspend fun clearCompletedAgenda(date: java.time.LocalDate) =
        db.withTransaction {
            val records =
                dao.agendaCompletions()
                    .filter { !it.hidden }
                    .associateBy { it.eventId to it.occurrenceDate }
            dao.agendaEvents().forEach { event ->
                AgendaRules.onDate(event.details, date, java.time.ZoneId.systemDefault()).forEach {
                    occurrence ->
                    if (records.containsKey(event.id to occurrence.start.toLocalDate().toString()))
                        removeAgendaOccurrence(event.id, occurrence.start.toLocalDate())
                }
            }
        }

    suspend fun saveAgendaTag(name: String, color: String, id: Long = 0): Long =
        db.withTransaction {
            val title = name.trim()
            require(title.isNotBlank() && title.length <= 30) { "标签名称应为 1–30 个字" }
            require(color.matches(Regex("#[0-9a-fA-F]{6}"))) { "标签颜色无效" }
            require(
                dao.agendaTags().none { it.id != id && it.name.equals(title, ignoreCase = true) }
            ) {
                "标签名称已存在"
            }
            if (id == 0L) dao.insert(AgendaTag(name = title, color = color))
            else {
                require(dao.agendaTags().any { it.id == id }) { "标签已被删除" }
                dao.update(AgendaTag(id, title, color))
                id
            }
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
            if (id != 0L) dao.deleteImportNote(id)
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

    suspend fun saveTimePlan(timeId: Long, plan: TimePlan) =
        db.withTransaction {
            val current = dao.timeTables().firstOrNull { it.id == timeId } ?: error("时间表已被删除")
            val generated = TimePlanning.generate(plan)
            val nodes =
                maxOf(
                    times(current).size,
                    dao.tables().filter { it.timeTableId == timeId }.maxOfOrNull { it.nodes }
                        ?: plan.count,
                    plan.count,
                )
            dao.update(
                current.copy(
                    timesJson =
                        encodeTimes(
                            generated + List((nodes - generated.size).coerceAtLeast(0)) { "" to "" }
                        ),
                    courseLen = plan.courseMinutes,
                    breakLen = plan.unifiedMinutes,
                    sameLen = false,
                    sameBreakLen = false,
                    scheduleJson = gson.toJson(plan),
                )
            )
        }

    suspend fun copyTable(source: Table): Long {
        val courses = dao.courses(source.id)
        return db.withTransaction {
            val id = dao.insert(source.copy(id = 0, name = source.name + "（副本）"))
            val copied = mutableMapOf<Long, Long>()
            courses.forEach { c ->
                val cid = dao.insert(c.course.copy(id = 0, tableId = id))
                copied[c.course.id] = cid
                dao.insert(c.sessions.map { it.copy(id = 0, courseId = cid) })
            }
            copySmartNotes(source.id, id, copied)
            id
        }
    }
}
