package com.itimetable.lab

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.google.gson.Gson
import com.itimetable.lab.domain.AgendaDraft
import com.itimetable.lab.integration.*
import java.io.File
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Two host-orchestrated stages, separated by terminating only the app's background process. */
@RunWith(AndroidJUnit4::class)
class AgendaLifecycleAcceptanceTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val context=inst.targetContext
    private val repo get()=(context.applicationContext as LabApplication).repository
    private val file get()=File(context.getExternalFilesDir(null),"agenda-lifecycle/probe.json")

    @Test fun prepareColdRestartScenario() = runBlocking {
        repo.initialize()
        check(!file.exists()) { "Clean up the previous lifecycle probe before preparing another" }
        val start=ZonedDateTime.now().plusSeconds(30).withNano(0)
        val id=repo.saveAgenda(AgendaDraft(title="进程恢复验证（示例）",startDate=start.toLocalDate().toString(),endDate=start.plusHours(1).toLocalDate().toString(),
            startTime=start.toLocalTime().toString(),endTime=start.plusHours(1).toLocalTime().toString(),alarmEnabled=true,alarmAdvanceMinutes=0,alarmMode="SILENT",
            countdownEnabled=true,countdownBeforeMinutes=20,countdownAfterMinutes=0))
        file.parentFile!!.mkdirs()
        file.writeText(Gson().toJson(mapOf("id" to id,"start" to start.toInstant().toEpochMilli())))
        AgendaScheduler.reschedule(context)
        assertTrue(context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.tag=="agenda.countdown.$id" })
        UiDevice.getInstance(inst).pressHome()
        Unit
    }

    @Test fun cleanupColdRestartScenario() = runBlocking {
        if (file.exists()) {
            val data=com.google.gson.JsonParser.parseString(file.readText()).asJsonObject
            val id=data["id"].asLong;val start=data["start"].asLong
            repo.dao.deleteAgendaEvent(id)
            AgendaScheduler.reschedule(context)
            context.getSystemService(NotificationManager::class.java).cancel("agenda.event.$id.$start",AgendaNotifications.EVENT_ID)
            file.delete()
        }
    }
}
