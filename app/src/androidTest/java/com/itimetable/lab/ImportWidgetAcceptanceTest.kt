package com.itimetable.lab

import android.appwidget.*
import android.content.*
import android.os.*
import android.view.*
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class ImportWidgetAcceptanceTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val context = instrument.targetContext
    private val device = UiDevice.getInstance(instrument)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var previous = emptyMap<String, String>()
    private var table = 0L
    private val checkpoint
        get() = File(context.cacheDir, "import-widget-test-settings.json")

    private var idle = 0L
    private val keys =
        listOf(
            "currentTable",
            "theme",
            "liquidGlass",
            "mergeAgendaCourses",
            "widgetStyle.week",
            "widgetStyle.day",
            "widgetStyle.courseDay",
            BrowserMode.KEY,
        )

    private fun all(view: View): List<View> =
        listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) }
            else emptyList()

    private fun await(label: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 15000
        while (!condition() && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        assertTrue(label, condition())
    }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists()) {
            val saved =
                repo.gson.fromJson<Map<String, String>>(
                    checkpoint.readText(),
                    object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type,
                )
            keys.forEach { key ->
                saved[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
            }
            saved["fixtureTable"]?.toLongOrNull()?.let { id ->
                if (repo.dao.table(id)?.name == "组件与导入验收") {
                    repo.dao.deleteTable(id)
                    repo.removeSetting("appearanceBefore140.$id")
                }
            }
        }
        previous = repo.settings()
        checkpoint.writeText(repo.gson.toJson(previous))
        idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
        table =
            repo.dao.insert(
                Table(
                    name = "组件与导入验收",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    nodes = 16,
                )
            )
        checkpoint.writeText(repo.gson.toJson(previous + ("fixtureTable" to table.toString())))
        repo.setting("currentTable", table.toString())
        repo.setting("theme", "浅色")
        repo.setting("liquidGlass", "true")
        repo.setting("mergeAgendaCourses", "false")
        repo.setting(BrowserMode.KEY, "false")
        repo.setting(
            "widgetStyle.week",
            repo.gson.toJson(WidgetStyles.get(emptyMap(), "week").copy(hideUntimedRows = false)),
        )
        repo.setting("widgetStyle.day", "")
        repo.setting("widgetStyle.courseDay", "")
        val record = repo.dao.table(table)!!
        for (day in 1..7) repo.saveCourse(
            record,
            CourseDraft(
                if (day == LocalDate.now().dayOfWeek.value) "数据结构与算法"
                else listOf("高等数学", "大学英语", "线性代数", "程序设计", "大学物理", "实验课程", "课程设计")[day - 1],
                Transfer.palette[day % Transfer.palette.size],
                meetings =
                    mutableListOf(
                        Meeting(
                            day = day,
                            startNode = if (day % 2 == 0) 3 else 1,
                            step = 2,
                            room = "教学楼${day}01",
                            teacher = "示例教师",
                        )
                    ),
            ),
        )
        repo.saveCourse(
            record,
            CourseDraft(
                "晚间实验",
                meetings = mutableListOf(Meeting(day = 1, startNode = 15, step = 2, room = "实验楼")),
            ),
        )
    }

    @After
    fun cleanup() = runBlocking {
        repo.dao.deleteTable(table)
        repo.removeSetting("appearanceBefore140.$table")
        keys.forEach { key ->
            previous[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
        checkpoint.delete()
        SystemRefresh.update(context)
        instrument.uiAutomation.dropShellPermissionIdentity()
        Configurator.getInstance().waitForIdleTimeout = idle
    }

    private fun shot(name: String) {
        val dir =
            File(context.getExternalFilesDir(null), "import-widget-acceptance").apply { mkdirs() }
        SystemClock.sleep(200)
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    private fun home(s: ActivityScenario<MainActivity>) {
        assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
        s.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    private fun host(provider: Class<*>, block: (Int, ActivityScenario<MainActivity>) -> Unit) {
        val manager = AppWidgetManager.getInstance(context)
        val host = AppWidgetHost(context, 20261130)
        val id = host.allocateAppWidgetId()
        try {
            instrument.uiAutomation.adoptShellPermissionIdentity(
                "android.permission.BIND_APPWIDGET"
            )
            try {
                assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, provider)))
            } finally {
                instrument.uiAutomation.dropShellPermissionIdentity()
            }
            runBlocking {
                repo.setting("widget.$id.table", table.toString())
                SystemRefresh.update(context)
            }
            ActivityScenario.launch(MainActivity::class.java).use { s ->
                home(s)
                s.onActivity { a ->
                    val view = host.createView(a, id, manager.getAppWidgetInfo(id))
                    a.setContentView(
                        FrameLayout(a).apply {
                            setBackgroundColor(0xffe9edf5.toInt())
                            addView(
                                view,
                                FrameLayout.LayoutParams(a.dp(336), a.dp(460), Gravity.CENTER),
                            )
                        }
                    )
                    host.startListening()
                    view.updateAppWidgetSize(Bundle(), 336, 460, 336, 460)
                }
                runBlocking { SystemRefresh.update(context) }
                block(id, s)
            }
        } finally {
            host.stopListening()
            host.deleteAppWidgetId(id)
            runBlocking { repo.removeSettingsWithPrefix("widget.$id.") }
        }
    }

    @Test
    fun schoolEntrySearchAndSelectionUseRealListRows() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            s.onActivity { it.openGlassTab("import") }
            assertNotNull(device.wait(Until.findObject(By.text("选择学校")), 7000))
            device.findObject(By.text("选择学校")).click()
            assertNotNull(device.wait(Until.findObject(By.text("搜索学校")), 7000))
            var total = 0
            var school = ""
            s.onActivity { a ->
                val list = all(a.root).filterIsInstance<ListView>().single()
                total = list.adapter.count
                assertTrue(total > 2000)
                val row = list.adapter.getView(0, null, list)
                school = row.findViewById<TextView>(android.R.id.text1).text.toString()
                assertTrue(school.isNotBlank())
                assertTrue(row is TextView)
                assertNull(row.findViewById<TextView>(android.R.id.text2))
                val search = all(a.root).filterIsInstance<EditText>().first { it.hint == "搜索学校" }
                search.setText("不存在的学校xyz")
                assertEquals(0, list.adapter.count)
                search.setText("")
                assertEquals(total, list.adapter.count)
                search.setText(school)
                assertTrue(list.adapter.count > 0)
            }
            shot("09-schools")
            val first = device.wait(Until.findObject(By.res("android:id/text1").text(school)), 7000)
            assertNotNull(first)
            first.click()
            await("School selection opens the teaching page") {
                var opened = false
                s.onActivity { opened = it.screen == "web" }
                opened
            }
            s.onActivity {
                assertEquals("web", it.screen)
                assertEquals(school, it.schoolName)
                assertNotNull(it.webView)
                it.webView?.stopLoading()
            }
            shot("10-school-browser")
        }
    }

    @Test
    fun weeklyProviderDeclaresThreeByThreeMinimumForBothUpgradeProviders() {
        val manager = AppWidgetManager.getInstance(context)
        val info =
            manager.installedProviders.first {
                it.provider == ComponentName(context, WeekWidget::class.java)
            }
        assertEquals(3, info.targetCellWidth)
        assertEquals(3, info.targetCellHeight)
        assertEquals((180 * context.resources.displayMetrics.density).toInt(), info.minResizeWidth)
        assertEquals((180 * context.resources.displayMetrics.density).toInt(), info.minResizeHeight)
        manager.getAppWidgetIds(ComponentName(context, WeekWidget::class.java)).forEach { id ->
            val options = manager.getAppWidgetOptions(id)
            instrument.sendStatus(
                0,
                Bundle().apply {
                    putString(
                        "stream",
                        "Week host $id: " +
                            options.keySet().associateWith { options.get(it) } +
                            "\n",
                    )
                },
            )
        }
        InstrumentationRegistry.getArguments().getString("cleanupWidgetId")?.toIntOrNull()?.let { id
            ->
            manager.getAppWidgetInfo(id)?.let { bound ->
                assertEquals(ComponentName(context, WeekWidget::class.java), bound.provider)
                instrument.uiAutomation.adoptShellPermissionIdentity(
                    "android.permission.BIND_APPWIDGET"
                )
                try {
                    AppWidgetHost(context, 20261130).deleteAppWidgetId(id)
                } finally {
                    instrument.uiAutomation.dropShellPermissionIdentity()
                }
            }
            assertNull(
                "The explicitly selected test widget must be removed",
                manager.getAppWidgetInfo(id),
            )
            runBlocking { repo.removeSettingsWithPrefix("widget.$id.") }
        }
        val legacyClass =
            context.classLoader.loadClass(compatibilityInstallationId() + ".integration.WeekWidget")
        host(legacyClass) { id, _ ->
            val legacy = manager.getAppWidgetInfo(id)
            assertEquals(info.minResizeWidth, legacy.minResizeWidth)
            assertEquals(info.minResizeHeight, legacy.minResizeHeight)
        }
    }

    @Test
    fun widgetCardsUseTheActualAppCardPaletteAndBoundTimes() {
        host(WeekWidget::class.java) { _, scenario ->
            assertNotNull(device.wait(Until.findObject(By.desc("第 1 节课表")), 12000))
            scenario.onActivity { a ->
                val data = a.data
                val app = ScheduleView(a, data, 1, {}, { _, _ -> }, {}, interactionEnabled = false)
                repeat(2) {
                    app.measure(
                        View.MeasureSpec.makeMeasureSpec(a.dp(336), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(a.dp(460), View.MeasureSpec.EXACTLY),
                    )
                    app.layout(0, 0, a.dp(336), a.dp(460))
                }
                val course =
                    data.courses.first { c ->
                        c.sessions.any { it.meeting.day == 1 && it.meeting.startNode == 1 }
                    }
                val tile =
                    all(app).first {
                        it.contentDescription?.toString()?.startsWith(course.course.name + "，") ==
                            true
                    }
                val appColor =
                    (tile.background as android.graphics.drawable.GradientDrawable)
                        .color!!
                        .defaultColor
                val renderer = WeekWidgetRenderer(data, 1, false, 304, 300)
                val image = renderer.row(0)
                val x = (34 + (304 - 34) / renderer.plan.days.size / 2f) * image.width / 304f
                val pixel = image.getPixel(x.toInt(), (3 * image.width / 304f).toInt())
                assertEquals(
                    android.graphics.Color.alpha(appColor),
                    android.graphics.Color.alpha(pixel),
                )
                assertTrue(
                    kotlin.math.abs(
                        android.graphics.Color.red(appColor) - android.graphics.Color.red(pixel)
                    ) <= 1
                )
                assertTrue(
                    kotlin.math.abs(
                        android.graphics.Color.green(appColor) - android.graphics.Color.green(pixel)
                    ) <= 1
                )
                assertTrue(
                    kotlin.math.abs(
                        android.graphics.Color.blue(appColor) - android.graphics.Color.blue(pixel)
                    ) <= 1
                )
                assertEquals(data.table.nodes, renderer.count)
                assertEquals(
                    data.times,
                    runBlocking {
                        repo.times(data.timeTables.first { it.id == data.table.timeTableId })
                    },
                )
            }
        }
    }

    @Test
    fun weeklyGridUsesNativeScrollingAndKeepsLatePeriods() {
        host(WeekWidget::class.java) { _, s ->
            assertNotNull(device.wait(Until.findObject(By.desc("第 1 节课表")), 15000))
            s.onActivity { a ->
                val nodes = all(a.window.decorView)
                val list = nodes.filterIsInstance<ListView>().first { it.id == R.id.widget_list }
                assertEquals(16, list.count)
                assertEquals(View.GONE, nodes.first { it.id == R.id.widget_image }.visibility)
                assertNotNull(
                    (nodes.first { it.id == R.id.widget_week_header } as ImageView).drawable
                )
            }
            shot("01-week-course")
            var headerY = 0
            s.onActivity { a ->
                val header = all(a.window.decorView).first { it.id == R.id.widget_week_header }
                val xy = IntArray(2)
                header.getLocationOnScreen(xy)
                headerY = xy[1]
            }
            s.onActivity { a ->
                all(a.window.decorView)
                    .filterIsInstance<ListView>()
                    .first { it.id == R.id.widget_list }
                    .setSelection(14)
            }
            assertNotNull(device.wait(Until.findObject(By.desc("第 15 节课表")), 8000))
            s.onActivity { a ->
                val xy = IntArray(2)
                all(a.window.decorView)
                    .first { it.id == R.id.widget_week_header }
                    .getLocationOnScreen(xy)
                assertEquals(headerY, xy[1])
            }
            shot("02-week-late-periods")
        }
    }

    @Test
    fun widgetWeekNavigationRunsInHostAndCanReturnToCurrentWeek() {
        host(WeekWidget::class.java) { id, s ->
            assertNotNull(device.wait(Until.findObject(By.desc("下一周")), 10000))
            device.findObject(By.desc("下一周")).click()
            await("next week saved") {
                runBlocking { repo.settings()["widget.$id.weekOffset"] == "1" }
            }
            assertNotNull(device.wait(Until.findObject(By.text("第 2 周 · 点此返回本周")), 7000))
            s.onActivity { a ->
                assertTrue(all(a.window.decorView).any { it is AppWidgetHostView })
            }
            device.findObject(By.desc("返回本周")).click()
            await("current week restored") {
                runBlocking { repo.settings()["widget.$id.weekOffset"] == "0" }
            }
            assertNotNull(device.wait(Until.findObject(By.text("第 1 周 · 点此返回本周")), 7000))
        }
    }

    @Test
    fun weeklyHostResizesAndSupportsDarkAppearance() {
        host(WeekWidget::class.java) { id, s ->
            for ((width, height) in listOf(257 to 206, 336 to 460, 356 to 540)) {
                s.onActivity { a ->
                    val view = all(a.window.decorView).filterIsInstance<AppWidgetHostView>().first()
                    view.layoutParams =
                        view.layoutParams.apply {
                            this.width = a.dp(width)
                            this.height = a.dp(height)
                        }
                    view.updateAppWidgetSize(Bundle(), width, height, width, height)
                }
                runBlocking { SystemRefresh.update(context) }
                SystemClock.sleep(700)
                val availableHeight =
                    AppWidgetManager.getInstance(context)
                        .getAppWidgetOptions(id)
                        .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                shot("03-week-${width}x$height")
                if (availableHeight >= 260)
                    assertNotNull(device.wait(Until.findObject(By.desc("下一周")), 10000))
                else assertNotNull(device.wait(Until.findObject(By.desc("第 1 节课表")), 10000))
                await("Responsive rows match the fixed header width") {
                    var matched = false
                    s.onActivity { a ->
                        val nodes = all(a.window.decorView)
                        val header =
                            (nodes.first { it.id == R.id.widget_week_header } as ImageView).drawable
                                as? android.graphics.drawable.BitmapDrawable
                        val list = nodes.first { it.id == R.id.widget_list } as ListView
                        val row =
                            all(list)
                                .filterIsInstance<ImageView>()
                                .firstOrNull { it.id == R.id.widget_week_row }
                                ?.drawable as? android.graphics.drawable.BitmapDrawable
                        matched =
                            header != null && row != null && header.bitmap.width == row.bitmap.width
                    }
                    matched
                }
                s.onActivity { a ->
                    val nodes = all(a.window.decorView)
                    val list = nodes.first { it.id == R.id.widget_list } as ListView
                    assertTrue(list.height > 0)
                    assertTrue(
                        "First period fits the available area",
                        list.getChildAt(0).height <= list.height,
                    )
                    assertEquals(
                        if (availableHeight >= 260) View.VISIBLE else View.GONE,
                        nodes.first { it.id == R.id.widget_week_navigation }.visibility,
                    )
                    assertEquals(
                        View.VISIBLE,
                        nodes.first { it.id == R.id.widget_week_header }.visibility,
                    )
                    val header = nodes.first { it.id == R.id.widget_week_header } as ImageView
                    val row =
                        all(list).filterIsInstance<ImageView>().first {
                            it.id == R.id.widget_week_row
                        }
                    assertEquals(
                        (header.drawable as android.graphics.drawable.BitmapDrawable).bitmap.width,
                        (row.drawable as android.graphics.drawable.BitmapDrawable).bitmap.width,
                    )
                    assertTrue(nodes.none { it is TextView && it.text.contains("Problem loading") })
                }
                shot("03-week-${width}x$height")
            }
            s.onActivity { a ->
                val view = all(a.window.decorView).filterIsInstance<AppWidgetHostView>().first()
                view.layoutParams =
                    view.layoutParams.apply {
                        width = a.dp(336)
                        height = a.dp(460)
                    }
                view.updateAppWidgetSize(Bundle(), 336, 460, 336, 460)
            }
            runBlocking {
                repo.setting("theme", "深色")
                repo.updateStyle(table) { background = "#172236" }
                SystemRefresh.update(context)
            }
            SystemClock.sleep(500)
            shot("04-week-dark")
        }
    }

    @Test
    fun todayCoursesUseCardsWithPeriodLocationAndNoCompletionCheckbox() {
        host(TodayWidget::class.java) { _, s ->
            assertNotNull(device.wait(Until.findObject(By.text("数据结构与算法")), 15000))
            assertNotNull(device.findObject(By.textContains("教学楼")))
            s.onActivity { a ->
                val nodes = all(a.window.decorView)
                assertTrue(
                    nodes.filter { it.id == R.id.widget_done }.all { it.visibility == View.GONE }
                )
                assertTrue(
                    nodes.filter { it.id == R.id.widget_row_card }.all { it.background != null }
                )
            }
            shot("05-today-course")
        }
    }

    @Test
    fun settingsCategoriesOpenTheirOwnedControls() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            s.onActivity { it.openGlassTab("settings") }
            shot("06-settings")
            s.onActivity { a ->
                val target = all(a.root).filterIsInstance<TextView>().first { it.text.toString() == "外观与显示" }
                val xy = IntArray(2)
                target.getLocationOnScreen(xy)
                a.root.findViewWithTag<ScrollView>("page_scroll").scrollBy(0, xy[1] - a.dp(160))
            }
            instrument.waitForIdleSync()
            assertNotNull(device.wait(Until.findObject(By.text("外观与显示")), 7000))
            device.findObject(By.text("外观与显示")).click()
            assertNotNull(device.wait(Until.findObject(By.text("课表外观")), 7000))
            assertNotNull(device.findObject(By.text("合并日程与课程")))
            shot("07-display-settings")
            s.onActivity { it.openGlassTab("settings") }
            s.onActivity { a ->
                val target =
                    all(a.root).filterIsInstance<TextView>().first { it.text.toString() == "提醒设置" }
                val xy = IntArray(2)
                target.getLocationOnScreen(xy)
                a.root.findViewWithTag<ScrollView>("page_scroll").scrollBy(0, xy[1] - a.dp(128))
            }
            device.wait(Until.findObject(By.text("提醒设置")), 5000)!!.click()
            assertNotNull(device.wait(Until.findObject(By.text("提醒声音与震感")), 7000))
            assertNotNull(device.findObject(By.text("课程提醒")))
            s.onActivity { it.openGlassTab("settings") }
            instrument.waitForIdleSync()
            s.onActivity { a ->
                val target =
                    all(a.root).filterIsInstance<TextView>().first {
                        it.text.toString() == "导入、备份与导出"
                    }
                val xy = IntArray(2)
                target.getLocationOnScreen(xy)
                a.root.findViewWithTag<ScrollView>("page_scroll").scrollBy(0, xy[1] - a.dp(128))
            }
            val dataEntry = device.wait(Until.findObject(By.text("导入、备份与导出")), 5000)
            assertNotNull(dataEntry)
            dataEntry!!.click()
            assertNotNull(device.wait(Until.findObject(By.text("教务与文件导入")), 7000))
            assertNotNull(device.findObject(By.text("备份与导出")))
        }
    }

    @Test
    fun originalHtmlImportAndDesktopModeWorkInTheActualBrowser() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            s.onActivity { a ->
                a.schoolName = "课程页面"
                a.schoolUrl = ""
                a.navigate("web")
            }
            assertNotNull(device.wait(Until.findObject(By.text("桌面")), 7000))
            lateinit var originalWeb: android.webkit.WebView
            s.onActivity { originalWeb = it.webView!! }
            device.findObject(By.text("桌面")).click()
            await("Desktop mode saved") {
                runBlocking { repo.settings()[BrowserMode.KEY] == "true" }
            }
            await("Browser survives a background data refresh") {
                var refreshed = false
                s.onActivity {
                    refreshed = it.data.settings[BrowserMode.KEY] == "true"
                    assertSame(originalWeb, it.webView)
                }
                refreshed
            }
            s.recreate()
            assertNotNull(device.wait(Until.findObject(By.text("手机")), 7000))
            s.onActivity {
                assertTrue(it.webView!!.settings.userAgentString.contains("X11; Linux x86_64"))
                it.webView!!.stopLoading()
            }
            device.findObject(By.text("手机")).click()
            await("Mobile mode restored") {
                runBlocking { repo.settings()[BrowserMode.KEY] == "false" }
            }
            s.onActivity { a ->
                assertFalse(a.webView!!.settings.useWideViewPort)
                assertFalse(a.webView!!.settings.userAgentString.contains("X11; Linux x86_64"))
                val toolbar =
                    all(a.glassScene)
                        .filterIsInstance<com.google.android.material.appbar.MaterialToolbar>()
                        .single()
                assertEquals(
                    "Original import, URL and desktop controls coexist with smart recognition",
                    setOf(1, 2, 4, 5),
                    (0 until toolbar.menu.size()).map { toolbar.menu.getItem(it).itemId }.toSet(),
                )
                a.webView!!.loadDataWithBaseURL(
                    "https://courses.example/",
                    """<html><head><meta charset="utf-8"></head><body><p>教务页面</p><iframe srcdoc='<table><tr><th>课程名称</th><th>星期</th><th>开始节数</th><th>结束节数</th><th>老师</th><th>地点</th><th>周数</th></tr><tr><td>页面课程</td><td>2</td><td>1</td><td>2</td><td>示例教师</td><td>A101</td><td>1-16</td></tr></table>'></iframe></body></html>""",
                    "text/html",
                    "utf-8",
                    null,
                )
            }
            await("Embedded timetable document ready") {
                val latch = CountDownLatch(1)
                val value = AtomicReference<String>()
                s.onActivity { a ->
                    a.webView!!.evaluateJavascript(
                        "document.querySelector('iframe')?.contentDocument?.querySelector('td')?.textContent"
                    ) {
                        value.set(it)
                        latch.countDown()
                    }
                }
                assertTrue(latch.await(5, TimeUnit.SECONDS))
                value.get() == "\"页面课程\""
            }
            s.onActivity { a ->
                val toolbar =
                    all(a.glassScene)
                        .filterIsInstance<com.google.android.material.appbar.MaterialToolbar>()
                        .single()
                toolbar.menu.performIdentifierAction(1, 0)
            }
            assertNotNull(device.wait(Until.findObject(By.text("导入预览")), 7000))
            s.onActivity { a ->
                assertEquals("页面课程", a.lastPreview!!.courses.single().name)
                assertEquals(1, a.lastPreview!!.courses.single().meetings.single().startNode)
            }
            assertNull(device.findObject(By.desc("第一周的第一天 日期选择")))
            shot("08-import-preview")
        }
    }

    @Test
    fun courseWidgetPlusKeepsBoundTable() {
        host(WeekWidget::class.java) { _, s ->
            lateinit var original: Intent
            s.onActivity { original = Intent(it.intent) }
            assertNotNull(device.wait(Until.findObject(By.desc("添加")), 10000))
            device.findObject(By.desc("添加")).click()
            assertNotNull(device.wait(Until.findObject(By.text("添加课程")), 10000))
            s.onActivity {
                assertEquals("editor", it.screen)
                assertEquals(table, it.data.table.id)
                it.editorSheet?.dismiss()
                it.intent = original
            }
        }
    }
}
