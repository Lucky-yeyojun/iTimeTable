package com.itimetable.lab

import android.app.*
import android.content.*
import android.database.sqlite.SQLiteDatabase
import android.os.*
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import com.itimetable.lab.ui.*
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AgendaAcceptanceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo get() = (context.applicationContext as LabApplication).repository
    private val eventIds = mutableListOf<Long>()
    private val tagIds = mutableListOf<Long>()
    private var previous = emptyMap<String,String>()
    private var idle = 0L
    private var tableId = 0L

    @Before fun setup() = runBlocking {
        repo.initialize(); previous = repo.settings()
        repo.setting("languageCode", "zh-CN"); repo.setting("language", "简体中文"); repo.setting("theme", "浅色")
        tableId = repo.dao.insert(Table(name = "日程验证课表", startDate = Rules.monday(LocalDate.now()).toString()))
        repo.setting("currentTable", tableId.toString())
        idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
    }
    @After fun cleanup() = runBlocking {
        context.stopService(Intent(context, AgendaAlarmService::class.java))
        eventIds.forEach { repo.dao.deleteAgendaEvent(it) }
        tagIds.forEach { repo.dao.deleteAgendaTag(it) }
        repo.dao.deleteTable(tableId)
        for (key in listOf("languageCode", "language", "theme", "currentTable")) previous[key]?.let { repo.setting(key,it) } ?: repo.removeSetting(key)
        SystemRefresh.update(context)
        context.getSystemService(NotificationManager::class.java).activeNotifications.filter { n ->
            eventIds.any { n.tag?.startsWith("agenda.event.$it.") == true }
        }.forEach { context.getSystemService(NotificationManager::class.java).cancel(it.tag,it.id) }
        Configurator.getInstance().waitForIdleTimeout = idle
    }
    private fun await(label: String, seconds: Int = 12, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds*1000L
        while (!condition() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100)
        assertTrue(label,condition())
    }
    private fun sample(title: String = "验收·会议", start: ZonedDateTime = ZonedDateTime.now().plusHours(1)) = AgendaDraft(
        title=title, location="图书馆 201", note="会议链接 https://example.invalid/meeting\n取件码 1234（示例）",
        startDate=start.toLocalDate().toString(), endDate=start.plusHours(1).toLocalDate().toString(),
        startTime=start.toLocalTime().withNano(0).toString(), endTime=start.plusHours(1).toLocalTime().withNano(0).toString())
    private fun save(draft: AgendaDraft): AgendaEvent = runBlocking {
        val id = repo.saveAgenda(draft); eventIds.add(id); repo.dao.agendaEvent(id)!!
    }
    private fun notifications() = context.getSystemService(NotificationManager::class.java).activeNotifications.toList()
    private fun hideKeyboard() {
        if (Build.VERSION.SDK_INT >= 29) inst.runOnMainSync {
            val ime=context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            android.view.inspector.WindowInspector.getGlobalWindowViews().forEach { ime.hideSoftInputFromWindow(it.windowToken,0) }
        }
        SystemClock.sleep(250)
    }
    private fun shot(name: String) {
        SystemClock.sleep(300)
        val folder=File(context.getExternalFilesDir(null),"agenda-acceptance").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(folder,"$name.png")))
    }
    private fun formControl(desc: String): UiObject2 {
        device.findObject(By.desc(desc))?.let { return it }
        val form=device.findObject(By.desc("日程表单滚动")) ?: error("Form not visible")
        form.scrollUntil(Direction.DOWN, Until.findObject(By.desc(desc)))?.let { return it }
        return form.scrollUntil(Direction.UP, Until.findObject(By.desc(desc))) ?: error("Control missing: $desc")
    }

    @Test fun migrationPreservesExistingTablesCoursesAndCreatesAgenda() = runBlocking {
        val name="agenda-migration-${System.nanoTime()}.db"
        val file=context.getDatabasePath(name)
        SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            db.execSQL("CREATE TABLE timetables(id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,name TEXT NOT NULL,timesJson TEXT NOT NULL,courseLen INTEGER NOT NULL,breakLen INTEGER NOT NULL,sameLen INTEGER NOT NULL DEFAULT 0,sameBreakLen INTEGER NOT NULL DEFAULT 0)")
            db.execSQL("CREATE TABLE tables(id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,name TEXT NOT NULL,startDate TEXT NOT NULL,maxWeek INTEGER NOT NULL,nodes INTEGER NOT NULL,timeTableId INTEGER NOT NULL,styleJson TEXT NOT NULL,sortOrder INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE courses(id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,tableId INTEGER NOT NULL,name TEXT NOT NULL,color TEXT NOT NULL,note TEXT NOT NULL,credit REAL NOT NULL,FOREIGN KEY(tableId) REFERENCES tables(id) ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX index_courses_tableId ON courses(tableId)")
            db.execSQL("CREATE TABLE meetings(id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,courseId INTEGER NOT NULL,day INTEGER NOT NULL,startNode INTEGER NOT NULL,step INTEGER NOT NULL,startWeek INTEGER NOT NULL,endWeek INTEGER NOT NULL,type INTEGER NOT NULL,room TEXT NOT NULL,teacher TEXT NOT NULL,ownTime INTEGER NOT NULL,startTime TEXT NOT NULL,endTime TEXT NOT NULL,weeks TEXT NOT NULL,level INTEGER NOT NULL,FOREIGN KEY(courseId) REFERENCES courses(id) ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX index_meetings_courseId ON meetings(courseId)")
            db.execSQL("INSERT INTO timetables VALUES(1,'旧时间表','',50,10,0,0)")
            db.execSQL("INSERT INTO tables VALUES(1,'原有课表','2026-09-07',20,12,1,'{}',0)")
            db.execSQL("INSERT INTO courses VALUES(1,1,'已有课程','#112233','已有备注',2.0)")
            db.execSQL("INSERT INTO meetings VALUES(1,1,1,1,2,1,20,0,'A101','示例教师',0,'','','',0)")
            db.version=2
        }
        val storeFile=File(context.cacheDir,"$name.preferences_pb")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val isolated=Repository(context,name,PreferenceDataStoreFactory.create(scope=scope,produceFile={storeFile}))
        try {
            isolated.initialize()
            assertEquals("已有课程",isolated.dao.courses(1).single().course.name)
            assertEquals("已有备注",isolated.dao.courses(1).single().course.note)
            assertEquals("A101",isolated.dao.courses(1).single().sessions.single().meeting.room)
            assertTrue(isolated.dao.agendaEvents().isEmpty())
            assertEquals("其他",isolated.dao.agendaTags().single().name)
        } finally { isolated.db.close();scope.cancel();context.deleteDatabase(name);storeFile.delete() }
    }

    @Test fun agendaCrudAndTagsPersistWithoutChangingCourseData() = runBlocking {
        val before=repo.dao.tables()
        val tag=repo.saveAgendaTag("验收标签${System.nanoTime()}","#35A584");tagIds.add(tag)
        val event=save(sample().apply { tagId=tag;alarmEnabled=true;countdownEnabled=false;repeat="WEEKLY" })
        assertEquals(event.details.note,repo.dao.agendaEvent(event.id)!!.details.note)
        assertEquals(tag,repo.dao.agendaEvent(event.id)!!.details.tagId)
        repo.saveAgenda(event.details.copy(title="验收·修改后",countdownEnabled=true),event.id)
        assertEquals(event.revision+1,repo.dao.agendaEvent(event.id)!!.revision)
        assertTrue(repo.dao.agendaEvent(event.id)!!.details.countdownEnabled)
        assertEquals(before,repo.dao.tables())
        repo.dao.deleteAgendaTag(tag)
        assertNull(repo.dao.agendaEvent(event.id)!!.details.tagId)
        repo.dao.deleteAgendaEvent(event.id)
        assertNull(repo.dao.agendaEvent(event.id))
    }

    @Test fun editorSavesNotesAndCalendarMonthWheelDoesNotCommitUntilDaySelected() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("日程导航")),10000))
            device.findObject(By.desc("日程导航")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("日程日期选择")),5000))
            shot("01-agenda")
            device.findObject(By.desc("添加日程")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("日程名称")),5000))
            device.findObject(By.desc("日程名称")).text="验收·拿快递"
            formControl("开始 日期选择").click()
            assertTrue(device.wait(Until.hasObject(By.desc("切换年月")),5000))
            shot("02-calendar")
            device.findObject(By.desc("切换年月")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("选择年份")),5000))
            shot("03-month-wheel")
            device.findObject(By.desc("完成年月选择")).click()
            device.pressBack()
            scenario.onActivity { assertEquals(LocalDate.now().toString(),it.agendaDraft.startDate) }
            val notes=formControl("日程备注")
            notes.text="取件码 1234（示例）\nhttps://example.invalid/meeting"
            device.findObject(By.desc("保存日程")).click()
            await("Event persisted") { runBlocking { repo.dao.agendaEvents().any { it.details.title=="验收·拿快递" } } }
            val saved=runBlocking { repo.dao.agendaEvents().first { it.details.title=="验收·拿快递" } }
            eventIds.add(saved.id)
            assertTrue(saved.details.note.contains("1234"))
            assertTrue(device.wait(Until.hasObject(By.desc("其他 验收·拿快递")),5000))
            shot("04-saved-event")
        }
    }

    @Test fun backgroundAlarmStopsAndCountdownIsIndependentAndCancelsOnEdit() = runBlocking {
        assertTrue("Notification permission is needed for this device check",AgendaNotifications.allowed(context))
        assertTrue("Exact alarm access is needed for this device check",AgendaNotifications.exact(context))
        val start=ZonedDateTime.now().plusSeconds(8).withNano(0)
        val event=save(sample(start=start).apply {
            alarmEnabled=true; alarmAdvanceMinutes=0;alarmMode="VIBRATE"
            countdownEnabled=true;countdownBeforeMinutes=20;countdownAfterMinutes=15
        })
        AgendaScheduler.reschedule(context)
        val countdown=notifications().first { it.tag=="agenda.countdown.${event.id}" }.notification
        assertTrue(countdown.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(countdown.extras.getBoolean("android.chronometerCountDown"))
        device.pressHome()
        await("Vibration alarm active",20) { AgendaAlarmService.state.value.count==1 }
        assertTrue(AgendaAlarmService.state.value.vibrating)
        assertFalse(AgendaAlarmService.state.value.ringing)
        val alarm=notifications().first { it.id==AgendaNotifications.ACTIVE_ID }.notification
        assertEquals(Notification.CATEGORY_ALARM,alarm.category)
        alarm.actions.first().actionIntent.send()
        await("Stop action removes alarm") { AgendaAlarmService.state.value.count==0 && notifications().none { it.id==AgendaNotifications.ACTIVE_ID } }
        repo.saveAgenda(event.details.copy(alarmEnabled=false,countdownEnabled=false),event.id)
        AgendaScheduler.reschedule(context)
        await("Disabled countdown removed") { notifications().none { it.tag=="agenda.countdown.${event.id}" } }
    }

    @Test fun editorCreatesColoredTagAndMinuteWheelCommitsOnlyOnSave() {
        val name = "标签${System.nanoTime()}"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("日程导航")),10000))
            device.findObject(By.desc("日程导航")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("添加日程")),5000))
            device.findObject(By.desc("添加日程")).click()
            formControl("标签 日程设置").click()
            assertTrue(device.wait(Until.hasObject(By.text("＋ 新增标签")),5000))
            device.findObject(By.text("＋ 新增标签")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("标签名称")),5000))
            device.findObject(By.desc("标签名称")).text=name
            hideKeyboard()
            device.findObject(By.desc("标签颜色颜色选择器")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("颜色十六进制")),5000))
            device.findObject(By.desc("颜色十六进制")).text="#35A584"
            hideKeyboard()
            device.findObject(By.text("确定颜色")).click()
            device.findObject(By.text("保存")).click()
            await("Colored tag persisted") { runBlocking { repo.dao.agendaTags().any { it.name==name && it.color=="#35A584" } } }
            val tag=runBlocking { repo.dao.agendaTags().first { it.name==name } };tagIds.add(tag.id)
            scenario.onActivity { assertEquals(tag.id,it.agendaDraft.tagId) }
            formControl("震动闹钟 / 强提醒").click()
            formControl("提前多久提醒 日程设置").click()
            assertTrue(device.wait(Until.hasObject(By.desc("提前多久提醒")),5000))
            val wheel=device.findObject(By.desc("提前多久提醒"));val box=wheel.visibleBounds
            SystemClock.sleep(350)
            device.swipe(box.centerX(),box.centerY()+box.height()/4,box.centerX(),box.centerY()-box.height()/4,25)
            SystemClock.sleep(650)
            scenario.onActivity { assertEquals(10,it.agendaDraft.alarmAdvanceMinutes) }
            device.findObject(By.text("保存")).click()
            scenario.onActivity { assertTrue(it.agendaDraft.alarmAdvanceMinutes>10) }
            shot("05-reminders-and-tag")
            device.findObject(By.desc("关闭添加日程")).click()
        }
    }

    @Test fun editorDraftSurvivesRecreationAndNotificationTap() {
        val event=save(sample())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("日程导航")),10000))
            scenario.onActivity { it.newAgenda() }
            assertTrue(device.wait(Until.hasObject(By.desc("日程名称")),5000))
            device.findObject(By.desc("日程名称")).text="尚未保存的草稿"
            hideKeyboard()
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.desc("日程名称")),5000))
            assertEquals("尚未保存的草稿",device.findObject(By.desc("日程名称")).text)
            scenario.onActivity { assertEquals("尚未保存的草稿",it.agendaDraft.title) }
            device.findObject(By.desc("关闭添加日程")).click()
        }
        // Exercise the real notification task outside ActivityScenario's task invoker.
        context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        try {
            assertTrue(device.wait(Until.hasObject(By.desc("日程导航")),10000))
            device.findObject(By.desc("日程导航")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("添加日程")),5000))
            device.findObject(By.desc("添加日程")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("日程名称")),5000))
            device.findObject(By.desc("日程名称")).text="尚未保存的草稿"
            hideKeyboard()
            AgendaNotifications.open(context,event,System.currentTimeMillis()).send()
            device.waitForIdle()
            assertTrue(device.hasObject(By.desc("日程名称")))
            assertEquals("尚未保存的草稿",device.findObject(By.desc("日程名称")).text)
        } finally {
            repeat(6) { if (device.currentPackageName==context.packageName) { device.pressBack();SystemClock.sleep(150) } }
            device.pressHome()
        }
    }

    @Test fun coldNotificationOpensAgendaWithoutStartingImport() {
        val event = save(sample())
        val start=LocalDate.parse(event.details.startDate).atTime(LocalTime.parse(event.details.startTime)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val intent=Intent(context,MainActivity::class.java).setAction("itimetable.OPEN_AGENDA")
            .setData(android.net.Uri.parse("itimetable://agenda/${event.id}/$start"))
            .putExtra("agendaEventId",event.id).putExtra("agendaStart",start)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("日程日期选择")),10000))
            SystemClock.sleep(500)
            assertFalse(device.hasObject(By.text("操作未完成")))
            scenario.onActivity { assertEquals("agenda",it.screen) }
        }
    }

    @org.junit.Ignore("设备布局检查按用户要求暂停")
    @Test fun editorDateAndSaveRemainReachableAtCurrentConfiguration() {
        runBlocking { repo.setting("theme","深色") }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("日程导航")),10000))
            scenario.onActivity { it.newAgenda() }
            assertTrue(device.wait(Until.hasObject(By.desc("日程名称")),5000))
            val input=device.findObject(By.desc("日程名称"));input.click();input.text="屏幕适配（示例）"
            SystemClock.sleep(500)
            val save=device.findObject(By.desc("保存日程")).visibleBounds
            assertTrue(save.top>=0 && save.bottom<=device.displayHeight && save.height()>0)
            device.pressBack()
            formControl("开始 日期选择").click()
            assertTrue(device.wait(Until.hasObject(By.desc("切换年月")),5000))
            val date=LocalDate.now().withDayOfMonth(7).toString()
            val day=device.findObject(By.desc("选择日期 $date")).visibleBounds
            assertTrue(day.left>=0 && day.right<=device.displayWidth && day.top>=0 && day.bottom<=device.displayHeight)
            shot("06-adaptive-calendar")
            device.findObject(By.desc("选择日期 $date")).click()
            formControl("震动闹钟 / 强提醒").click()
            formControl("倒计时常驻提醒").click()
            formControl("标签 日程设置")
            shot("07-adaptive-reminders")
            device.findObject(By.desc("关闭添加日程")).click()
        }
    }

    @Test fun silentModePostsWithoutStartingAlarmServiceAndRejectsStaleRevision() = runBlocking {
        val event=save(sample(start=ZonedDateTime.now().minusSeconds(1)).apply { alarmEnabled=true;alarmAdvanceMinutes=0;alarmMode="SILENT" })
        val start=LocalDate.parse(event.details.startDate).atTime(LocalTime.parse(event.details.startTime)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        context.sendBroadcast(AgendaScheduler.intent(context,event,start,"ALARM"))
        await("Silent notification delivered") { notifications().any { it.tag=="agenda.event.${event.id}.$start" } }
        assertEquals(0,AgendaAlarmService.state.value.count)
        if (Build.VERSION.SDK_INT >= 26) assertEquals("agenda_SILENT",notifications().first { it.tag=="agenda.event.${event.id}.$start" }.notification.channelId)
        val revised=event.details.copy(title="验收·更新后的名称")
        repo.saveAgenda(revised,event.id)
        context.getSystemService(NotificationManager::class.java).cancel("agenda.event.${event.id}.$start",AgendaNotifications.EVENT_ID)
        context.sendBroadcast(AgendaScheduler.intent(context,event,start,"ALARM"))
        SystemClock.sleep(500)
        assertTrue(notifications().none { it.tag=="agenda.event.${event.id}.$start" })
    }

    @Test fun ringAndVibrateCanHandleTwoSimultaneousEventsAndDeletionStopsOnlyStaleOne() = runBlocking {
        val now=ZonedDateTime.now().plusSeconds(5).withNano(0)
        val first=save(sample("验收·闹钟一",now).apply { alarmEnabled=true;alarmAdvanceMinutes=0;alarmMode="RING_VIBRATE" })
        val second=save(sample("验收·闹钟二",now).apply { alarmEnabled=true;alarmAdvanceMinutes=0;alarmMode="VIBRATE" })
        AgendaScheduler.reschedule(context)
        device.pressHome()
        await("Both events active") { AgendaAlarmService.state.value.count==2 }
        await("Alarm audio playing") { AgendaAlarmService.state.value.ringing }
        repo.dao.deleteAgendaEvent(first.id);AgendaScheduler.reschedule(context)
        await("Deleted event stopped; vibration event retained") { AgendaAlarmService.state.value.count==1 && !AgendaAlarmService.state.value.ringing }
        context.startService(Intent(context,AgendaAlarmService::class.java).setAction("STOP"))
        await("All stopped") { AgendaAlarmService.state.value.count==0 }
    }
}
