package com.itimetable.lab

import android.appwidget.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.*
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import com.itimetable.lab.ui.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class TimeWidget23Test {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val keys = listOf("currentTable", "theme", "liquidGlass", "mergeAgendaCourses")

    private data class Saved(
        val prefs: Map<String, String>,
        var table: Long = 0,
        var time: Long = 0,
    )

    private lateinit var saved: Saved
    private val checkpoint
        get() = File(context.cacheDir, "time23-checkpoint.json")

    private fun persist() {
        checkpoint.writeText(repo.gson.toJson(saved))
    }

    private suspend fun restore(s: Saved) {
        keys.forEach { key ->
            s.prefs[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
        if (repo.dao.table(s.table)?.name == "时间组件验收") {
            repo.dao.deleteTable(s.table)
            repo.removeSetting("appearanceBefore140.${s.table}")
        }
        if (repo.dao.timeTables().any { it.id == s.time && it.name == "时间组件验收" })
            repo.dao.deleteTimeTable(s.time)
    }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists())
            restore(repo.gson.fromJson(checkpoint.readText(), Saved::class.java))
        saved = Saved(repo.settings().filterKeys { it in keys })
        persist()
        saved.time =
            repo.dao.insert(
                TimeTable(name = "时间组件验收", timesJson = repo.encodeTimes(Rules.defaultTimes))
            )
        persist()
        saved.table =
            repo.dao.insert(
                Table(
                    name = "时间组件验收",
                    timeTableId = saved.time,
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    nodes = 12,
                    styleJson =
                        repo.gson.toJson(
                            Style(hideUntimedRows = false, showOtherWeekCourse = false)
                        ),
                )
            )
        persist()
        repo.setting("currentTable", saved.table.toString())
        repo.setting("theme", "浅色")
        repo.setting("liquidGlass", "true")
        repo.setting("mergeAgendaCourses", "false")
        val table = repo.dao.table(saved.table)!!
        for ((day, node, name, color) in
            listOf(
                listOf("1", "1", "高等数学", "#A4C3F0"),
                listOf("3", "3", "大学英语", "#9FD8D2"),
                listOf("5", "5", "设计基础", "#F4C9DD"),
            )) repo.saveCourse(
            table,
            CourseDraft(
                name,
                color,
                meetings =
                    mutableListOf(
                        Meeting(
                            day = day.toInt(),
                            startNode = node.toInt(),
                            step = 2,
                            startWeek = 1,
                            endWeek = 1,
                            room = "A101",
                        )
                    ),
            ),
        )
        repo.saveCourse(
            table,
            CourseDraft(
                "第二周实验",
                "#D3BCEB",
                meetings =
                    mutableListOf(
                        Meeting(
                            day = 1,
                            startNode = 9,
                            step = 2,
                            startWeek = 2,
                            endWeek = 2,
                            room = "B202",
                        )
                    ),
            ),
        )
    }

    @After
    fun cleanup() = runBlocking {
        restore(saved)
        checkpoint.delete()
        SystemRefresh.update(context)
    }

    private fun all(v: View): List<View> =
        listOf(v) +
            if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else emptyList()

    private fun windows() = WindowInspector.getGlobalWindowViews().flatMap(::all)

    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12000
        while (!check() && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        assertTrue(label, check())
    }

    private fun shot(name: String) {
        val dir =
            File(context.getExternalFilesDir(null), "time-widget23-acceptance").apply { mkdirs() }
        SystemClock.sleep(200)
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    private fun home(s: ActivityScenario<MainActivity>) {
        assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
    }

    private fun editor(s: ActivityScenario<MainActivity>) {
        s.onActivity {
            it.navigate("times")
            it.showTimePlanEditor(it.data.timeTables.first { t -> t.id == saved.time })
        }
        assertNotNull(device.wait(Until.findObject(By.text("应用时间配置")), 5000))
    }

    private fun input(s: ActivityScenario<MainActivity>, label: String, value: String) {
        s.onActivity {
            windows()
                .filterIsInstance<EditText>()
                .first { v -> v.tag == "time_plan_input:$label" }
                .setText(value)
        }
    }

    private fun toggle(s: ActivityScenario<MainActivity>) {
        s.onActivity {
            windows()
                .filterIsInstance<IosToggle>()
                .first { v -> v.contentDescription == "区分大小课间" }
                .performClick()
        }
        SystemClock.sleep(250)
    }

    private fun period(s: ActivityScenario<MainActivity>, n: Int): String {
        var value = ""
        s.onActivity {
            value =
                windows()
                    .filterIsInstance<TextView>()
                    .first { v -> v.tag == "time_plan_period:$n" }
                    .text
                    .toString()
        }
        return value
    }

    @Test
    fun liveEditorSwitchesBreakModesAndSavesThePreview() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            editor(s)
            toggle(s)
            input(s, "统一课间时长", "15")
            assertEquals("09:05 – 09:55", period(s, 2))
            assertEquals("10:10 – 11:00", period(s, 3))
            toggle(s)
            s.onActivity {
                assertTrue(
                    windows().filterIsInstance<EditText>().any { it.tag == "time_plan_input:小课间时长" }
                )
                assertFalse(
                    windows().filterIsInstance<EditText>().any {
                        it.tag == "time_plan_input:统一课间时长"
                    }
                )
            }
            input(s, "小课间时长", "5")
            input(s, "大课间时长", "25")
            assertEquals("08:55 – 09:45", period(s, 2))
            assertEquals("10:10 – 11:00", period(s, 3))
            s.onActivity { a ->
                windows()
                    .filterIsInstance<ScrollView>()
                    .first { it.tag == "time_plan_scroll" }
                    .scrollTo(0, a.dp(300))
            }
            shot("time-plan-breaks")
            device.findObject(By.text("应用时间配置")).click()
            await("Time plan persisted") {
                runBlocking {
                    repo.dao.timeTables().first { it.id == saved.time }.scheduleJson.isNotBlank()
                }
            }
            val t = runBlocking { repo.dao.timeTables().first { it.id == saved.time } }
            val plan = repo.gson.fromJson(t.scheduleJson, TimePlan::class.java)
            assertTrue(plan.distinguishBreaks)
            assertEquals(5, plan.smallMinutes)
            assertEquals(25, plan.largeMinutes)
            assertEquals("10:10", runBlocking { repo.times(t)[2].first })
        }
    }

    @Test
    fun absoluteRestMenusAndUnsavedCancellationWork() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            editor(s)
            s.onActivity {
                (windows().filterIsInstance<TextView>().first { it.text == "设置方式" }.parent as View)
                    .performClick()
            }
            assertNotNull(device.wait(Until.findObject(By.desc("选择 按起止时间")), 5000))
            device.findObject(By.desc("选择 按起止时间")).click()
            s.onActivity {
                assertTrue(windows().filterIsInstance<TextView>().any { it.text == "午休开始" })
                assertTrue(windows().filterIsInstance<TextView>().any { it.text == "午休结束" })
            }
            assertEquals("13:30 – 14:20", period(s, 5))
            s.onActivity { a ->
                windows()
                    .filterIsInstance<ScrollView>()
                    .first { it.tag == "time_plan_scroll" }
                    .scrollTo(0, a.dp(450))
            }
            shot("time-plan-rests")
            device.findObject(By.desc("关闭课程时间与课间设置")).click()
            assertNotNull(device.wait(Until.findObject(By.text("放弃本次编辑？")), 5000))
            device.findObject(By.text("放弃并关闭")).click()
            assertEquals(
                "",
                runBlocking { repo.dao.timeTables().first { it.id == saved.time }.scheduleJson },
            )
        }
    }

    @Test
    fun invalidInputDisablesApplyingWithoutChangingSavedTimes() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            editor(s)
            input(s, "全天节数", "61")
            s.onActivity {
                assertFalse(
                    windows().filterIsInstance<TextView>().first { it.text == "应用时间配置" }.isEnabled
                )
            }
            assertEquals(
                "",
                runBlocking { repo.dao.timeTables().first { it.id == saved.time }.scheduleJson },
            )
            input(s, "全天节数", "4")
            input(s, "下午节数", "0")
            s.onActivity {
                assertEquals(View.GONE, windows().first { it.tag == "time_plan_lunch" }.visibility)
            }
            input(s, "全天节数", "12")
            input(s, "下午节数", "4")
            s.onActivity {
                assertEquals(
                    View.VISIBLE,
                    windows().first { it.tag == "time_plan_lunch" }.visibility,
                )
                assertEquals(
                    View.VISIBLE,
                    windows().first { it.tag == "time_plan_afternoon" }.visibility,
                )
            }
            device.findObject(By.desc("关闭课程时间与课间设置")).click()
            // The edits were restored to the original plan, so closing must not ask to discard.
            assertTrue(device.wait(Until.gone(By.desc("关闭课程时间与课间设置")),5000))
            assertNull(device.findObject(By.text("放弃本次编辑？")))
        }
    }

    private fun host(block: (Int, ActivityScenario<MainActivity>) -> Unit) {
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 2026113023)
        val id = host.allocateAppWidgetId()
        try {
            inst.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
            try {
                assertTrue(
                    manager.bindAppWidgetIdIfAllowed(
                        id,
                        ComponentName(context, WeekWidget::class.java),
                    )
                )
            } finally {
                inst.uiAutomation.dropShellPermissionIdentity()
            }
            runBlocking { repo.setting("widget.$id.table", saved.table.toString()) }
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                home(s)
                s.onActivity { a ->
                    val view = host.createView(a, id, manager.getAppWidgetInfo(id))
                    a.setContentView(
                        FrameLayout(a).apply {
                            addView(
                                view,
                                FrameLayout.LayoutParams(a.dp(336), a.dp(460), Gravity.CENTER),
                            )
                        }
                    )
                    host.startListening()
                    view.updateAppWidgetSize(Bundle(), 336, 460, 336, 460)
                }
                block(id, s)
            }
        } finally {
            host.stopListening()
            host.deleteAppWidgetId(id)
            runBlocking { repo.removeSettingsWithPrefix("widget.$id.") }
        }
    }

    @Test
    fun dateSnapshotRebindsTheNativeWeeklyCollection() = host { id, s ->
        runBlocking { SystemRefresh.update(context) }
        assertNotNull(device.wait(Until.findObject(By.text("第 1 周 · 点此返回本周")), 10000))
        val date = Rules.monday(LocalDate.now()).plusDays(7)
        val snap = runBlocking { repo.snapshot() }
        runBlocking { Widgets.update(context, repo, snap, date, setOf(id)) }
        assertNotNull(device.wait(Until.findObject(By.text("第 2 周 · 点此返回本周")), 10000))
        // The header can update before RemoteViews replaces the collection view.
        await("Date-bound collection can scroll to the late period") {
            s.onActivity { a ->
                all(a.window.decorView).filterIsInstance<ListView>().firstOrNull {
                    it.id == R.id.widget_list && it.count > 8
                }?.let { list ->
                    if (list.firstVisiblePosition < 8) list.setSelection(8)
                }
            }
            device.findObject(By.desc("第 9 节课表")) != null
        }
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
        val expected =
            WeekWidgetRenderer(
                snap,
                2,
                false,
                WeekWidgetAppearance.width(context, options) - 16,
                WeekWidgetAppearance.bodyHeight(WeekWidgetAppearance.height(context, options)),
                date,
            )
        s.onActivity { a ->
            val image =
                all(a.window.decorView).filterIsInstance<ImageView>().first {
                    it.contentDescription == "第 9 节课表"
                }
            assertTrue(expected.row(8).sameAs((image.drawable as BitmapDrawable).bitmap))
            assertEquals(
                "${date.monthValue}月${date.dayOfMonth}日 周一",
                all(a.window.decorView)
                    .filterIsInstance<TextView>()
                    .first { it.id == R.id.widget_title }
                    .text
                    .toString(),
            )
        }
        shot("widget-date-forward")
        context.sendBroadcast(
            Intent(context, WidgetClockReceiver::class.java).setAction("itimetable.WIDGET_DAY")
        )
        assertNotNull(device.wait(Until.findObject(By.text("第 1 周 · 点此返回本周")), 10000))
    }

    @Test
    fun configuredPinCallbackAppliesTheSelectedTable() = host { id, _ ->
        context.sendBroadcast(
            Intent(context, WidgetPinnedReceiver::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra("provider", WeekWidget::class.java.name)
                .putExtra("table", saved.table)
                .putExtra("dark", true)
                .putExtra("token", "owned-test-$id")
        )
        await("Pin callback saved configuration") {
            runBlocking { repo.settings()["widget.$id.dark"] == "true" }
        }
        assertEquals(saved.table.toString(), runBlocking { repo.settings()["widget.$id.table"] })
    }

    @Test
    fun addEntryOpensConfigurationAndManualHelp() {
        ActivityScenario.launch<WidgetConfigActivity>(
                Intent(context, WidgetConfigActivity::class.java)
                    .putExtra("pinProvider", WeekWidget::class.java.name)
            )
            .use {
                assertNotNull(device.wait(Until.findObject(By.text("绑定课表")), 10000))
                assertNotNull(device.findObject(By.text("添加到桌面")))
                shot("widget-pin-config")
                val help = device.findObject(By.text("手动添加方式"))
                if (help == null) device.swipe(540, 1450, 540, 650, 20)
                assertNotNull(device.wait(Until.findObject(By.text("手动添加方式")), 5000))
                device.findObject(By.text("手动添加方式")).click()
                assertNotNull(device.wait(Until.findObject(By.text("手动添加桌面小组件")), 5000))
                device.findObject(By.text("返回")).click()
            }
    }

    @Test
    fun weeklyPreviewUsesNativeGridAndExportsOnlySyntheticCourses() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            s.onActivity { it.navigate("widget") }
            val snap = runBlocking { repo.snapshot() }
            val expected = Widgets.render(snap, 0)
            s.onActivity { a ->
                val preview =
                    all(a.root).filterIsInstance<ImageView>().first {
                        it.contentDescription == "本周课表示例预览"
                    }
                assertTrue(expected.sameAs((preview.drawable as BitmapDrawable).bitmap))
            }
            val dir =
                File(context.getExternalFilesDir(null), "time-widget23-acceptance").apply {
                    mkdirs()
                }
            File(dir, "preview-course-week-native.png").outputStream().use {
                expected.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
}
