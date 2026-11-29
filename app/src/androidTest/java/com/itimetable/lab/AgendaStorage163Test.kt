package com.itimetable.lab

import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** All destructive policy and migration cases use their own database and preferences. */
@RunWith(AndroidJUnit4::class)
class AgendaStorage163Test {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "agenda163-${System.nanoTime()}.db"
    private val file = File(context.cacheDir, "$name.preferences_pb")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = PreferenceDataStoreFactory.create(scope = scope) { file }
    private var repo = Repository(context, name, store)
    private val day = LocalDate.now()

    @Before fun setup() = runBlocking { repo.initialize() }

    @After
    fun cleanup() = runBlocking {
        repo.db.close()
        scope.coroutineContext[Job]!!.cancelAndJoin()
        context.deleteDatabase(name)
        file.delete()
        Unit
    }

    private suspend fun event(title: String, repeat: String = "NONE") =
        repo.saveAgenda(
            AgendaDraft(
                title = title,
                startDate = day.toString(),
                endDate = day.toString(),
                repeat = repeat,
            )
        )

    @Test
    fun migrationFromThreePreservesCoursesAndAgendaAndAddsCascadingState() = runBlocking {
        val id = event("migration")
        val table = repo.dao.tables().first()
        val course =
            repo.dao.insert(Course(tableId = table.id, name = "preserved", color = "#112233"))
        repo.db.close()
        SQLiteDatabase.openDatabase(
                context.getDatabasePath(name).path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use {
                it.execSQL("DROP TABLE agenda_completions")
                it.execSQL("ALTER TABLE timetables DROP COLUMN scheduleJson")
                it.version = 3
            }
        repo = Repository(context, name, store)
        val snapshot = repo.snapshot()
        assertEquals("migration", snapshot.agendaEvents.single().details.title)
        assertEquals(course, snapshot.courses.single().course.id)
        assertEquals(table.id, snapshot.table.id)
        repo.setAgendaCompleted(id, day, true)
        assertNotNull(repo.dao.agendaCompletion(id, "$day"))
        repo.dao.deleteAgendaEvent(id)
        assertTrue(repo.dao.agendaCompletions().isEmpty())
    }

    @Test
    fun keptCompletionAndUndoAreIsolatedToOneRecurringOccurrence() = runBlocking {
        val id = event("daily", "DAILY")
        val completion = repo.setAgendaCompleted(id, day, true)!!
        assertEquals(AgendaCompletionRules.KEEP, completion.mode)
        assertEquals(0L, completion.deleteAt)
        assertNull(repo.snapshot().completion(id, day.plusDays(1)))
        repo.setAgendaCompleted(id, day, false)
        assertNull(repo.dao.agendaCompletion(id, "$day"))
        assertNotNull(repo.dao.agendaEvent(id))
    }

    @Test
    fun changingModeOnlyChangesNewCompletions() = runBlocking {
        val keep = event("keep")
        val auto = event("auto")
        val now = Instant.now()
        repo.setAgendaCompleted(keep, day, true, now)
        repo.setting(AgendaCompletionRules.MODE_KEY, AgendaCompletionRules.AUTO)
        val completion = repo.setAgendaCompleted(auto, day, true, now)!!
        assertEquals(now.toEpochMilli() + 10000, completion.deleteAt)
        assertEquals(1, repo.cleanupAgenda(now.plusSeconds(11)))
        assertNull(repo.dao.agendaEvent(auto))
        assertEquals(AgendaCompletionRules.KEEP, repo.dao.agendaCompletion(keep, "$day")!!.mode)
        assertNotNull(repo.dao.agendaEvent(keep))
    }

    @Test
    fun clearingCompletedDoesNotDeletePendingOrFutureRepeats() = runBlocking {
        val repeated = event("series", "DAILY")
        val completed = event("completed")
        val pending = event("pending")
        repo.setAgendaCompleted(repeated, day, true)
        repo.setAgendaCompleted(completed, day, true)
        repo.clearCompletedAgenda(day)
        assertNotNull(repo.dao.agendaEvent(repeated))
        assertTrue(repo.snapshot().completion(repeated, day)!!.hidden)
        assertNull(repo.snapshot().completion(repeated, day.plusDays(1)))
        assertEquals(
            1,
            AgendaRules.onDate(
                    repo.dao.agendaEvent(repeated)!!.details,
                    day.plusDays(1),
                    ZoneId.systemDefault(),
                )
                .size,
        )
        assertNull(repo.dao.agendaEvent(completed))
        assertNotNull(repo.dao.agendaEvent(pending))
    }

    @Test
    fun retentionRemovesOnlyExpiredCompletedInstances() = runBlocking {
        val old = event("old")
        val pending = event("pending")
        val series = event("series", "DAILY")
        val now = Instant.now()
        val time = now.minusSeconds(31 * 86400L).toEpochMilli()
        repo.dao.putCompletion(
            AgendaCompletionRecord(old, "$day", time, AgendaCompletionRules.KEEP)
        )
        repo.dao.putCompletion(
            AgendaCompletionRecord(series, "$day", time, AgendaCompletionRules.KEEP)
        )
        repo.setting(AgendaCompletionRules.RETENTION_KEY, "0")
        assertEquals(0, repo.cleanupAgenda(now))
        repo.setting(AgendaCompletionRules.RETENTION_KEY, "30")
        assertEquals(2, repo.cleanupAgenda(now))
        assertNull(repo.dao.agendaEvent(old))
        assertNotNull(repo.dao.agendaEvent(pending))
        assertNotNull(repo.dao.agendaEvent(series))
        assertTrue(repo.snapshot().completion(series, day)!!.hidden)
        assertNull(repo.snapshot().completion(series, day.plusDays(1)))
    }

    @Test
    fun titleEditsKeepCompletionAndScheduleEditsResetIt() = runBlocking {
        val id = event("title")
        repo.setAgendaCompleted(id, day, true)
        val before = repo.dao.agendaEvent(id)!!.details
        repo.saveAgenda(before.copy(title = "new title"), id)
        assertNotNull(repo.dao.agendaCompletion(id, "$day"))
        repo.saveAgenda(before.copy(startTime = "08:00"), id)
        assertNull(repo.dao.agendaCompletion(id, "$day"))
    }

    @Test
    fun legacyPendingDeadlineIsMigratedWithoutChangingTheDefault() = runBlocking {
        val id = event("legacy", "DAILY")
        val due = System.currentTimeMillis() + 60000
        repo.setting("agendaDone.$id", "$due")
        repo.db.close()
        repo = Repository(context, name, store)
        repo.initialize()
        assertFalse(repo.settings().containsKey("agendaDone.$id"))
        assertEquals(AgendaCompletionRules.KEEP, AgendaCompletionRules.mode(repo.settings()))
        val completion = repo.dao.agendaCompletion(id, "$day")!!
        assertEquals(AgendaCompletionRules.AUTO, completion.mode)
        assertEquals(due, completion.deleteAt)
        repo.cleanupAgenda(Instant.ofEpochMilli(due + 1))
        assertNotNull(repo.dao.agendaEvent(id))
        assertTrue(repo.snapshot().completion(id, day)!!.hidden)
        assertNull(repo.snapshot().completion(id, day.plusDays(1)))
    }
}
