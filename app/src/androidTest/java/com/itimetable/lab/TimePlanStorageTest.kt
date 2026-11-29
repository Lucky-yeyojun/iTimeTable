package com.itimetable.lab

import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimePlanStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "time23-${System.nanoTime()}.db"
    private val file = File(context.cacheDir, "$name.preferences_pb")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = PreferenceDataStoreFactory.create(scope = scope) { file }
    private var repo = Repository(context, name, store)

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
    fun migrationFourToFiveKeepsExistingTimesAndCourses() = runBlocking {
        val before = repo.snapshot()
        val id =
            repo.dao.insert(Course(tableId = before.table.id, name = "保留课程", color = "#123456"))
        repo.db.close()
        SQLiteDatabase.openDatabase(
                context.getDatabasePath(name).path,
                null,
                SQLiteDatabase.OPEN_READWRITE,
            )
            .use {
                it.execSQL("ALTER TABLE timetables DROP COLUMN scheduleJson")
                it.version = 4
            }
        repo = Repository(context, name, store)
        val after = repo.snapshot()
        assertEquals(before.times, after.times)
        assertEquals(id, after.courses.single().course.id)
        assertEquals("", after.timeTables.first().scheduleJson)
    }

    @Test
    fun bothBreakModesAndRestSettingsPersistWithGeneratedTimes() = runBlocking {
        val id = repo.dao.timeTables().first().id
        for (different in listOf(false, true)) {
            val plan =
                TimePlan(
                    distinguishBreaks = different,
                    lunch = PeriodRest(true, 90, "12:30", "14:00"),
                    afternoonRest = PeriodRest(minutes = 45),
                )
            repo.saveTimePlan(id, plan)
            val saved = repo.dao.timeTables().first { it.id == id }
            assertEquals(plan, repo.gson.fromJson(saved.scheduleJson, TimePlan::class.java))
            assertEquals(TimePlanning.generate(plan), repo.times(saved).take(plan.count))
            assertTrue(repo.times(saved).drop(plan.count).all { it.first.isBlank() })
            val copy = repo.dao.insert(saved.copy(id = 0, name = "副本"))
            assertEquals(
                saved.scheduleJson,
                repo.dao.timeTables().first { it.id == copy }.scheduleJson,
            )
        }
    }

    @Test
    fun invalidPlanLeavesStoredTimesUntouched() = runBlocking {
        val before = repo.dao.timeTables().first()
        assertTrue(
            runCatching { repo.saveTimePlan(before.id, TimePlan(start = "23:00")) }.isFailure
        )
        assertEquals(before, repo.dao.timeTables().first())
    }
}
