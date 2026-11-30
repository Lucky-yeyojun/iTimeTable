package com.itimetable.lab

import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmartStorageTest {
    @Test
    fun undoAlsoProtectsEditsToStillIncompleteFacts() = runBlocking {
        val before = repo.snapshot()
        val id = repo.importSmart(SmartImport.example(), null, before.table.id, "metadata")
        val table = repo.dao.table(id)!!
        val course = repo.dao.courses(id).first { it.course.name == "设计基础" }
        val raw =
            repo.gson.fromJson(
                repo.dao.importNote(course.course.id)!!.payload,
                SmartCourse::class.java,
            )
        raw.meetings.single().weeks = "待公布"
        repo.saveSmartCourse(table, course.course.id, raw)
        assertTrue(runCatching { repo.undoSmart("metadata") }.isFailure)
        assertTrue(repo.dao.importNote(course.course.id)!!.payload.contains("待公布"))
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "smart20-" + System.nanoTime() + ".db"
    private val file = File(context.cacheDir, name + ".preferences_pb")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preferences = PreferenceDataStoreFactory.create(scope = scope) { file }
    private var repo = Repository(context, name, preferences)

    @Before fun setup() = runBlocking { repo.initialize() }

    @After
    fun cleanup() = runBlocking {
        repo.db.close()
        scope.coroutineContext[Job]!!.cancelAndJoin()
        context.deleteDatabase(name)
        file.delete()
        Unit
    }

    @Test
    fun migrationFiveToSixKeepsExistingData() = runBlocking {
        val before = repo.snapshot()
        repo.saveCourse(before.table, CourseDraft(name = "迁移保留课程"))
        repo.db.close()
        SQLiteDatabase.openDatabase(
                context.getDatabasePath(name).path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use {
                it.execSQL("DROP TABLE import_notes")
                it.execSQL("DROP TABLE import_batches")
                it.version = 5
            }
        repo = Repository(context, name, preferences)
        val after = repo.snapshot()
        assertEquals(before.times, after.times)
        assertEquals("迁移保留课程", after.courses.single().course.name)
        assertTrue(after.importNotes.isEmpty())
        assertTrue(after.importBatches.isEmpty())
    }

    @Test
    fun partialCoursesAreSavedWithoutInventedTimesOrWeeks() = runBlocking {
        val before = repo.snapshot()
        val source = SmartImport.example().copy(periods = listOf(SmartPeriod(1, "08:00", null)))
        val id = repo.importSmart(source, null, before.table.id, "partial")
        repo.setting("currentTable", id.toString())
        val after = repo.snapshot()
        assertEquals(3, after.courses.size)
        assertEquals(3, after.importNotes.size)
        assertEquals(2, after.courses.sumOf { it.sessions.size })
        assertTrue(after.times.all { it.first.isBlank() })
        assertFalse(after.importBatches.single().mondayConfirmed)
        assertEquals("08:00", after.smartSource().periods.single().start)
        assertEquals("学校暂未公布上课周次", after.courses.first { it.course.name == "设计基础" }.course.note)
    }

    @Test
    fun importRetryIsIdempotentAndUndoKeepsOriginalTable() = runBlocking {
        val before = repo.snapshot()
        val one = repo.importSmart(SmartImport.example(), null, before.table.id, "retry")
        assertEquals(one, repo.importSmart(SmartImport.example(), null, before.table.id, "retry"))
        assertEquals(before.tables.size + 1, repo.dao.tables().size)
        assertEquals(before.table.id, repo.undoSmart("retry"))
        assertEquals(before.tables, repo.dao.tables())
        assertEquals(before.timeTables, repo.dao.timeTables())
    }

    @Test
    fun confirmingMondayDoesNotCascadeDeleteSourceNotes() = runBlocking {
        val old = repo.snapshot()
        val id = repo.importSmart(SmartImport.example(), null, old.table.id, "monday")
        val notes = repo.dao.importNotes(id)
        repo.confirmSmartMonday(id, LocalDate.of(2026, 9, 7))
        assertTrue(repo.dao.importBatches(id).single().mondayConfirmed)
        assertEquals(notes, repo.dao.importNotes(id))
        assertEquals("2026-09-07", repo.dao.table(id)!!.startDate)
        assertTrue(runCatching { repo.confirmSmartMonday(id, LocalDate.of(2026, 9, 8)) }.isFailure)
    }

    @Test
    fun copyAndBackupRetainAllIncompleteInformation() = runBlocking {
        val before = repo.snapshot()
        val id = repo.importSmart(SmartImport.example(), null, before.table.id, "copy")
        val copy = repo.copyTable(repo.dao.table(id)!!)
        repo.setting("currentTable", copy.toString())
        val snapshot = repo.snapshot()
        assertEquals(3, snapshot.importNotes.size)
        val restored = SmartArchive.read(SmartArchive.write(snapshot.smartSource()))!!
        val imported = repo.importSmart(restored, null, copy, "restored")
        assertEquals(3, repo.dao.courses(imported).size)
        assertEquals(3, repo.dao.importNotes(imported).size)
        assertEquals(snapshot.smartSource().courses, restored.courses)
    }

    @Test
    fun completingMissingWeekUpdatesOnlyThatCourse() = runBlocking {
        val before = repo.snapshot()
        val id = repo.importSmart(SmartImport.example(), null, before.table.id, "edit")
        val table = repo.dao.table(id)!!
        val course = repo.dao.courses(id).first { it.course.name == "设计基础" }
        val raw =
            repo.gson.fromJson(
                repo.dao.importNote(course.course.id)!!.payload,
                SmartCourse::class.java,
            )
        raw.meetings.single().weeks = "2-17"
        repo.saveSmartCourse(table, course.course.id, raw)
        val after = repo.dao.courses(id)
        assertEquals(3, after.sumOf { it.sessions.size })
        assertEquals(
            "2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17",
            after.first { it.course.id == course.course.id }.sessions.single().meeting.weeks,
        )
        assertTrue(runCatching { repo.undoSmart("edit") }.isFailure)
        assertNotNull(repo.dao.table(before.table.id))
    }

    @Test
    fun configuredTimesAndEditorProfileRoundTrip() = runBlocking {
        val before = repo.snapshot()
        val plan = TimePlan(distinguishBreaks = true, smallMinutes = 5, largeMinutes = 15)
        val source =
            SmartImport.example().apply {
                periods =
                    TimePlanning.generate(plan).mapIndexed { i, p ->
                        SmartPeriod(i + 1, p.first, p.second)
                    }
                timePlan = plan
                style = Style(itemHeight = 74)
            }
        val id = repo.importSmart(source, LocalDate.of(2026, 11, 30), before.table.id, "profile")
        repo.setting("currentTable", id.toString())
        val snapshot = repo.snapshot()
        assertEquals(74, snapshot.style.itemHeight)
        val restored = SmartArchive.read(SmartArchive.write(snapshot.smartSource()))!!
        assertEquals(plan, restored.timePlan)
        assertEquals(snapshot.times.take(12).map { it.first }, restored.periods.map { it.start })
    }
}
