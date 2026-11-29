package com.itimetable.lab

import android.app.*
import android.appwidget.*
import android.content.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import com.itimetable.lab.ui.MainActivity
import com.itimetable.lab.ui.currentExport
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val device = UiDevice.getInstance(instrumentation)
    private var tableId = 0L
    private var previous = ""

    @Before
    fun setUp() = runBlocking {
        repo.initialize()
        previous = repo.settings()["currentTable"].orEmpty()
        tableId =
            repo.dao.insert(
                Table(
                    name = "自动验收课表",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    nodes = 12,
                )
            )
        val table = repo.dao.tables().first { it.id == tableId }
        repo.saveCourse(
            table,
            CourseDraft(
                "验收数学",
                meetings =
                    mutableListOf(
                        Meeting(day = 1, teacher = "张老师", room = "A101"),
                        Meeting(day = 4, startNode = 3, step = 2, type = 2),
                    ),
            ),
        )
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun tearDown() = runBlocking {
        repo.dao.deleteTable(tableId)
        repo.setting("currentTable", previous)
        Unit
    }

    private fun capture(name: String) {
        device.executeShellCommand("mkdir -p /sdcard/Download/itimetable-acceptance")
        device.executeShellCommand("screencap -p /sdcard/Download/itimetable-acceptance/$name.png")
    }

    @Test
    fun repositoryEditsCopiesAndCascades() = runBlocking {
        val table = repo.dao.tables().first { it.id == tableId }
        val original = repo.dao.courses(tableId).single()
        assertEquals(2, original.sessions.size)
        val copied = repo.copyTable(table)
        try {
            assertEquals(2, repo.dao.courses(copied).single().sessions.size)
            val edit =
                original.draft().apply {
                    name = "验收修改"
                    meetings.removeAt(1)
                }
            repo.saveCourse(table, edit, original.course.id)
            assertEquals("验收修改", repo.dao.courses(tableId).single().course.name)
            assertEquals(1, repo.dao.courses(tableId).single().sessions.size)
            repo.dao.deleteCourse(original.course.id)
            assertTrue(repo.dao.courses(tableId).isEmpty())
            assertEquals("验收数学", repo.dao.courses(copied).single().course.name)
        } finally {
            repo.dao.deleteTable(copied)
        }
    }

    @Test
    fun failedImportPreservesExistingCourses() = runBlocking {
        val table = repo.dao.tables().first { it.id == tableId }
        val invalid =
            ParsedSchedule(
                courses =
                    listOf(CourseDraft("无效", meetings = mutableListOf(Meeting(startNode = 30))))
            )
        assertTrue(runCatching { repo.importSchedule(invalid, table, true) }.isFailure)
        assertEquals("验收数学", repo.dao.courses(tableId).single().course.name)
    }

    @Test
    fun originalBackupImportsRendersAndExportsOnDevice() = runBlocking {
        val parsed =
            Transfer.readBackup(
                instrumentation.context.assets
                    .open("original-export.itimetable_schedule")
                    .bufferedReader()
                    .use { it.readText() }
            )
        val id = repo.importSchedule(parsed, null, false)
        try {
            repo.setting("currentTable", id.toString())
            val snapshot = repo.snapshot()
            assertEquals(4, snapshot.courses.size)
            assertEquals(5, snapshot.courses.sumOf { it.sessions.size })
            assertEquals(
                "分享_实验作息",
                snapshot.timeTables.first { it.id == snapshot.table.timeTableId }.name,
            )
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertTrue(device.wait(Until.hasObject(By.desc("分享课表")), 10000))
                capture("05-original-backup-import")
                var exported = ""
                scenario.onActivity { activity ->
                    exported = Transfer.backup(activity.currentExport())
                }
                java.io
                    .File(context.getExternalFilesDir(null), "replica-export.itimetable_schedule")
                    .writeText(exported)
                device.executeShellCommand(
                    "cp /sdcard/Android/data/com.itimetable.lab/files/replica-export.itimetable_schedule /sdcard/Download/itimetable-acceptance/replica-export.itimetable_schedule"
                )
                val restored = Transfer.readBackup(exported)
                assertEquals(parsed.courses, restored.courses)
                device.findObject(By.desc("分享课表")).click()
                assertTrue(device.wait(Until.hasObject(By.text("导出为备份")), 5000))
                assertNotNull(device.findObject(By.text("在线分享课表")))
                device.pressBack()
            }
        } finally {
            val importedTime = repo.dao.tables().first { it.id == id }.timeTableId
            repo.dao.deleteTable(id)
            repo.dao.deleteTimeTable(importedTime)
            repo.setting("currentTable", tableId.toString())
        }
        Unit
    }

    @Test
    fun courseCanBeAddedThroughUiAndSurvivesActivityRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("添加课程")), 15000))
            capture("01-schedule")
            device.findObject(By.desc("添加课程")).click()
            assertTrue(device.wait(Until.hasObject(By.text("保存")), 5000))
            val input = device.findObject(By.clazz("android.widget.EditText"))
            assertNotNull(input)
            input.text = "UI验收课程"
            device.wait(Until.findObject(By.text("保存")), 5000).click()
            assertTrue(device.wait(Until.hasObject(By.textContains("UI验收课程")), 10000))
            capture("02-added")
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.textContains("UI验收课程")), 10000))
            device.findObject(By.desc("更多")).click()
            assertTrue(device.wait(Until.hasObject(By.text("课表设置")), 5000))
            assertNull(device.findObject(By.text("苏大生活")))
            device.findObject(By.text("课表设置")).click()
            assertTrue(device.wait(Until.hasObject(By.text("第一周的第一天")), 5000))
            capture("03-table-settings")
        }
    }

    @Test
    fun standardWidgetProvidersRenderData() = runBlocking {
        val data = repo.snapshot()
        val bitmap = Widgets.render(data, 0)
        assertEquals(720, bitmap.width)
        assertTrue(bitmap.height >= 700)
        assertTrue(bitmap.getPixel(48, 80) != bitmap.getPixel(719, 699))
        val whiteGlyphPixels =
            (62 until 148).sumOf { y ->
                (46 until 130).count { x -> bitmap.getPixel(x, y) and 0xffffff == 0xffffff }
            }
        assertTrue("Course labels must remain visible on the widget bitmap", whiteGlyphPixels > 20)
        bitmap.recycle()
        val manager = AppWidgetManager.getInstance(context)
        val installed =
            manager.installedProviders.filter { it.provider.packageName == context.packageName }
        assertEquals(4, installed.size)
        val host = AppWidgetHost(context, 20261126)
        val id = host.allocateAppWidgetId()
        try {
            val provider = ComponentName(context, WeekWidget::class.java)
            assertTrue(
                "Test setup must grant AppWidget binding",
                manager.bindAppWidgetIdIfAllowed(id, provider),
            )
            SystemRefresh.update(context)
            assertEquals(provider, manager.getAppWidgetInfo(id).provider)
            assertTrue(manager.getAppWidgetIds(provider).contains(id))
        } finally {
            host.deleteAppWidgetId(id)
        }
    }

    @Test
    fun schoolWithoutPresetUrlCanOpenAddressEditor() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("添加课程")), 10000))
            scenario.onActivity {
                it.schoolName = "教务验收"
                it.schoolUrl = ""
                it.screen = "web"
                it.render()
            }
            assertTrue(device.wait(Until.hasObject(By.text("打开网址")), 5000))
            device.findObject(By.text("打开网址")).click()
            assertTrue(device.wait(Until.hasObject(By.text("教务系统网址")), 5000))
            capture("06-school-address")
            device.findObject(By.desc("关闭教务系统网址")).click()
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.text("打开网址")), 5000))
        }
    }

    @Test
    fun nativeCollectionWidgetShowsCourseThroughSystemHost() = runBlocking {
        val table = repo.dao.tables().first { it.id == tableId }
        repo.saveCourse(
            table,
            CourseDraft(
                "桌面组件验收",
                meetings =
                    mutableListOf(
                        Meeting(day = LocalDate.now().dayOfWeek.value, startNode = 5, step = 2)
                    ),
            ),
        )
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 20261127)
        val id = host.allocateAppWidgetId()
        try {
            assertTrue(
                manager.bindAppWidgetIdIfAllowed(
                    id,
                    ComponentName(context, TodayWidget::class.java),
                )
            )
            SystemRefresh.update(context)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertTrue(device.wait(Until.hasObject(By.desc("添加课程")), 10000))
                scenario.onActivity { activity ->
                    activity.setContentView(
                        host.createView(activity, id, manager.getAppWidgetInfo(id))
                    )
                    host.startListening()
                }
                SystemRefresh.update(context)
                assertTrue(
                    "Native widget collection must contain today's course",
                    device.wait(Until.hasObject(By.text("桌面组件验收")), 15000),
                )
                capture("04-native-widget")
            }
        } finally {
            host.stopListening()
            host.deleteAppWidgetId(id)
        }
    }

    @Test
    fun courseNotificationsAreScheduledAndDelivered() = runBlocking {
        device.executeShellCommand("pm grant com.itimetable.lab android.permission.POST_NOTIFICATIONS")
        val old = repo.settings()["reminder"].orEmpty()
        val manager = context.getSystemService(NotificationManager::class.java)
        try {
            repo.setting("reminder", "true")
            SystemRefresh.update(context)
            assertTrue(
                context
                    .getSharedPreferences("scheduled_alarms", 0)
                    .getStringSet("ids", emptySet())
                    .orEmpty()
                    .isNotEmpty()
            )
            context.sendBroadcast(
                Intent(context, ReminderReceiver::class.java)
                    .putExtra("notificationId", 20261126)
                    .putExtra("title", "课程提醒验收")
                    .putExtra("body", "实验通知")
            )
            val until = android.os.SystemClock.elapsedRealtime() + 5000
            while (
                manager.activeNotifications.none { it.id == 20261126 } &&
                    android.os.SystemClock.elapsedRealtime() < until
            ) android.os.SystemClock.sleep(100)
            assertEquals(
                "课程提醒验收",
                manager.activeNotifications
                    .first { it.id == 20261126 }
                    .notification
                    .extras
                    .getString("android.title"),
            )
        } finally {
            manager.cancel(20261126)
            repo.setting("reminder", old)
            SystemRefresh.update(context)
        }
    }
}
