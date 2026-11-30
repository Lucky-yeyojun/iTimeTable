package com.itimetable.lab

import android.graphics.Point
import android.os.SystemClock
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var tableId = 0L
    private var previous = emptyMap<String, String>()
    private var idleTimeout = 0L

    @Before
    fun setup() = runBlocking {
        idleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 300
        repo.initialize()
        previous = repo.settings()
        for ((k, v) in
            mapOf("liquidGlass" to "true", "reduceMotion" to "false", "theme" to "浅色")) repo
            .setting(k, v)
        tableId =
            repo.dao.insert(
                Table(
                    name = "交互验收课表",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    styleJson = repo.gson.toJson(Style(itemHeight = 40, hideUntimedRows = true)),
                )
            )
        val table = repo.dao.tables().first { it.id == tableId }
        for ((node, name) in listOf(3 to "上方边界课程", 10 to "下方边界课程")) repo.saveCourse(
            table,
            CourseDraft(
                name,
                color = "#4B8DF7",
                meetings = mutableListOf(Meeting(day = 3, startNode = node, step = 2)),
            ),
        )
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        Configurator.getInstance().waitForIdleTimeout = idleTimeout
        repo.dao.deleteTable(tableId)
        for (k in listOf("currentTable", "liquidGlass", "reduceMotion", "theme")) previous[k]?.let {
            repo.setting(k, it)
        } ?: repo.removeSetting(k)
    }

    private fun home(scenario: ActivityScenario<MainActivity>) {
        scenario.onActivity { if (it.screen != "schedule") it.openGlassTab("schedule") }
        assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 15000))
        SystemClock.sleep(400)
    }

    private fun shot(name: String) {
        SystemClock.sleep(300)
        val dir = File(context.getExternalFilesDir(null), "gesture-acceptance").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    private fun select(scenario: ActivityScenario<MainActivity>, node: Int) {
        val point = Point()
        scenario.onActivity { a ->
            val c = a.root.findViewWithTag<FrameLayout>("day_column_3")
            val p = IntArray(2)
            c.getLocationOnScreen(p)
            point.set(
                p[0] + c.width / 2,
                p[1] + a.dp(a.data.style.itemHeight + 2) * (node * 2 - 1) / 2,
            )
        }
        device.click(point.x, point.y)
        assertNotNull(device.wait(Until.findObject(By.descContains("创建选中课程")), 5000))
    }

    @Test
    fun blankSelectionCancelsOnSecondTapAndPrefillsOnePeriod() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            select(s, 6)
            shot("01-grid-selection")
            val point = device.findObject(By.descContains("创建选中课程")).visibleBounds
            var rowHeight = 0
            s.onActivity { rowHeight = it.dp(it.data.style.itemHeight + 2) }
            device.click(point.centerX(), point.centerY() + rowHeight)
            assertNull(device.findObject(By.descContains("创建选中课程")))
            s.onActivity {
                assertNull(it.root.findViewWithTag<ScheduleView>("schedule_view").creation)
            }
            select(s, 7)
            device.findObject(By.descContains("上方边界课程")).click()
            assertNull(device.findObject(By.descContains("创建选中课程")))
            device.pressBack()
            select(s, 6)
            device.findObject(By.descContains("创建选中课程")).click()
            assertNotNull(device.wait(Until.findObject(By.desc("课程名称")), 5000))
            s.onActivity {
                assertEquals(3, it.draft.meetings.first().day)
                assertEquals(6, it.draft.meetings.first().startNode)
                assertEquals(1, it.draft.meetings.first().step)
            }
            shot("02-prefilled-editor")
            device.findObject(By.desc("关闭课程表单")).click()
            assertNull(device.findObject(By.descContains("创建选中课程")))
        }
    }

    @Test
    fun sundayLongPressKeepsFullWidthAndPlacesHandleOnLeft() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            val point = Point()
            var expectedWidth = 0
            s.onActivity { a ->
                val c = a.root.findViewWithTag<FrameLayout>("day_column_7")
                val p = IntArray(2)
                c.getLocationOnScreen(p)
                point.set(p[0] + c.width / 2, p[1] + a.dp(a.data.style.itemHeight + 2) * 3 / 2)
                expectedWidth = c.width - a.dp(2)
            }
            device.swipe(point.x, point.y, point.x, point.y, 65)
            val box = device.wait(Until.findObject(By.descContains("创建选中课程")), 5000).visibleBounds
            val handle = device.findObject(By.descContains("拖拽课程跨度")).visibleBounds
            assertEquals(expectedWidth, box.width())
            assertTrue("Rightmost handle should sit on the left", handle.right < box.left)
            shot("11-sunday-handle")
            device.findObject(By.descContains("创建选中课程")).click()
            s.onActivity { assertEquals(7, it.draft.meetings.first().day) }
        }
    }

    @Test
    fun settingsAndImportScrollWithFloatingInsets() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            for (destination in listOf("settings", "import")) {
                s.onActivity { it.openGlassTab(destination) }
                SystemClock.sleep(600)
                var before = 0
                s.onActivity {
                    before =
                        it.root.findViewWithTag<android.widget.ScrollView>("page_scroll").scrollY
                }
                device.swipe(
                    device.displayWidth / 2,
                    device.displayHeight * 3 / 4,
                    device.displayWidth / 2,
                    device.displayHeight / 3,
                    30,
                )
                SystemClock.sleep(600)
                s.onActivity {
                    val scroll = it.root.findViewWithTag<android.widget.ScrollView>("page_scroll")
                    val range =
                        scroll.getChildAt(0).height + scroll.paddingTop + scroll.paddingBottom -
                            scroll.height
                    if (range > 0) assertTrue("$destination must scroll", scroll.scrollY > before)
                    assertFalse(
                        "$destination must not block an impossible scroll",
                        range <= 0 && scroll.canScrollVertically(1),
                    )
                }
            }
            shot("12-scrolling-import")
        }
    }

    @Test
    fun draggingBothDirectionsClampsCollisionAndAutoPresents() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            select(s, 6)
            var row = 0
            s.onActivity { row = it.dp(it.data.style.itemHeight + 2) }
            var box = device.findObject(By.descContains("拖拽课程跨度")).visibleBounds
            device.swipe(box.centerX(), box.centerY(), box.centerX(), box.centerY() + row * 3, 25)
            assertNotNull(device.wait(Until.findObject(By.desc("课程名称")), 5000))
            s.onActivity {
                val m = it.draft.meetings.first()
                assertEquals(6, m.startNode)
                assertEquals(4, m.step)
            }
            shot("03-drag-down-prefill")
            device.findObject(By.desc("关闭课程表单")).click()
            select(s, 6)
            box = device.findObject(By.descContains("拖拽课程跨度")).visibleBounds
            device.swipe(box.centerX(), box.centerY(), box.centerX(), box.centerY() - row * 4, 25)
            assertNotNull(device.wait(Until.findObject(By.desc("课程名称")), 5000))
            s.onActivity {
                val m = it.draft.meetings.first()
                assertEquals(5, m.startNode)
                assertEquals(2, m.step)
            }
            device.findObject(By.desc("课程名称")).text = "拖拽保存课程"
            device.findObject(By.text("保存")).click()
            assertNotNull(device.wait(Until.findObject(By.descContains("拖拽保存课程")), 7000))
            assertNull(device.findObject(By.descContains("创建选中课程")))
        }
    }

    @Test
    fun weekAndPeriodSheetsKeepPendingEditsAndLinkedBounds() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            select(s, 6)
            device.findObject(By.descContains("创建选中课程")).click()
            device.findObject(By.text("周数")).click()
            device.wait(Until.findObject(By.desc("快捷双周")), 5000).click()
            assertTrue(device.findObject(By.desc("第2周")).isChecked)
            assertFalse(device.findObject(By.desc("第1周")).isChecked)
            val first = device.findObject(By.desc("第2周")).visibleBounds
            val last = device.findObject(By.desc("第10周")).visibleBounds
            device.swipe(first.centerX(), first.centerY(), last.centerX(), last.centerY(), 25)
            assertFalse(device.findObject(By.desc("第2周")).isChecked)
            assertFalse(device.findObject(By.desc("第10周")).isChecked)
            assertTrue(device.findObject(By.desc("第12周")).isChecked)
            shot("04-week-chips")
            device.findObject(By.desc("关闭周数")).click()
            val discard = device.wait(Until.findObject(By.text("放弃并关闭")), 5000)
            assertNotNull("Changed weeks require confirmation before discarding", discard)
            discard.click()
            s.onActivity { assertTrue(Rules.active(it.draft.meetings.first(), 1)) }
            assertTrue(device.wait(Until.gone(By.desc("关闭周数")), 3000))
            SystemClock.sleep(400)
            device.findObject(By.text("周数")).click()
            device.wait(Until.findObject(By.desc("快捷单周")), 5000).click()
            device.findObjects(By.text("保存")).last().click()
            s.onActivity {
                assertTrue(Rules.active(it.draft.meetings.first(), 1))
                assertFalse(Rules.active(it.draft.meetings.first(), 2))
            }
            device.findObject(By.text("节数")).click()
            val wheel = device.wait(Until.findObject(By.desc("开始节次")), 5000).visibleBounds
            device.swipe(
                wheel.centerX(),
                wheel.centerY() + 45,
                wheel.centerX(),
                wheel.centerY() - 120,
                30,
            )
            SystemClock.sleep(800)
            shot("05-period-wheels")
            device.findObjects(By.text("保存")).last().click()
            s.onActivity {
                val m = it.draft.meetings.first()
                assertTrue(m.startNode > 6)
                assertTrue(m.step >= 1)
            }
            device.findObject(By.desc("自定义时间")).click()
            s.onActivity { a ->
                val m = a.draft.meetings.first()
                val expected =
                    a.data.times.getOrNull(m.startNode - 1)?.first?.takeIf { it.isNotBlank() }
                        ?: "08:00"
                assertEquals(expected, m.startTime)
            }
            val activeStart = java.util.concurrent.atomic.AtomicReference<String>()
            s.onActivity { activeStart.set(it.draft.meetings.first().startTime) }
            assertNotNull(device.wait(Until.findObject(By.text(activeStart.get())), 3000))
        }
    }

    @Test
    fun horizontalPagingStartsOnCourseAndKeepsTitleDatesInSync() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            val tile = device.findObject(By.descContains("上方边界课程")).visibleBounds
            device.swipe(
                tile.centerX(),
                tile.centerY(),
                device.displayWidth / 12,
                tile.centerY(),
                30,
            )
            SystemClock.sleep(500)
            s.onActivity {
                assertEquals(2, it.selectedWeek)
                assertEquals(2, it.root.findViewWithTag<ScheduleView>("schedule_view").week)
                assertTrue(
                    it.glassScene.chrome
                        .findViewWithTag<android.widget.TextView>("schedule_header_week")
                        .text
                        .contains("第 2 周")
                )
            }
            val next = Rules.courseDate(Rules.monday(LocalDate.now()).toString(), 2, 3)
            assertNotNull(device.findObject(By.desc("$next，周三")))
            shot("06-next-week")
            val y = tile.centerY()
            device.swipe(device.displayWidth / 8, y, device.displayWidth * 7 / 8, y, 30)
            SystemClock.sleep(500)
            s.onActivity { assertEquals(1, it.selectedWeek) }
            device.swipe(device.displayWidth / 8, y, device.displayWidth * 7 / 8, y, 30)
            SystemClock.sleep(400)
            s.onActivity { assertEquals(1, it.selectedWeek) }
            device.swipe(
                device.displayWidth * 6 / 7,
                device.displayHeight * 2 / 3,
                device.displayWidth * 6 / 7,
                device.displayHeight / 3,
                30,
            )
            SystemClock.sleep(400)
            shot("11-vertical-scroll")
            s.onActivity {
                assertEquals(1, it.selectedWeek)
                val scroll = it.root.findViewWithTag<ScheduleView>("schedule_view").scroll
                assertTrue(
                    "scrollY=${scroll.scrollY}, child=${scroll.getChildAt(0).height}, viewport=${scroll.height}, padding=${scroll.paddingTop}+${scroll.paddingBottom}",
                    scroll.scrollY > 0,
                )
            }
        }
    }

    @Test
    fun liquidNavigationFollowsFingerAndSettlesOnTarget() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            val bar = device.findObject(By.desc("课表导航")).visibleBounds
            val end = device.findObject(By.desc("全局设置导航")).visibleBounds
            val time = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float) {
                val event =
                    android.view.MotionEvent.obtain(
                        time,
                        SystemClock.uptimeMillis(),
                        action,
                        x,
                        bar.centerY().toFloat(),
                        0,
                    )
                instrumentation.uiAutomation.injectInputEvent(event, true)
                event.recycle()
            }
            send(android.view.MotionEvent.ACTION_DOWN, bar.centerX().toFloat())
            for (i in 1..7) {
                send(
                    android.view.MotionEvent.ACTION_MOVE,
                    bar.centerX() + (end.centerX() - bar.centerX()) * i / 7f,
                )
                SystemClock.sleep(18)
            }
            var moving = 0f
            s.onActivity {
                moving = it.glassScene.tabs!!.visualPosition
                assertTrue(moving > 0.2f && moving < 3.1f)
            }
            val dir =
                File(context.getExternalFilesDir(null), "gesture-acceptance").apply { mkdirs() }
            assertTrue(device.takeScreenshot(File(dir, "09-liquid-stretch.png")))
            send(android.view.MotionEvent.ACTION_UP, end.centerX().toFloat())
            assertNotNull(device.wait(Until.findObject(By.text("当前课表")), 5000))
            SystemClock.sleep(650)
            s.onActivity { assertEquals(3f, it.glassScene.tabs!!.visualPosition, .02f) }
            shot("10-liquid-settled")
        }
    }

    @Test
    fun themeCardsShowSelectionAndManualChoiceTurnsOffSystemFollow() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            home(s)
            s.onActivity {
                it.screen = "settings"
                it.render()
                it.showThemePicker()
            }
            assertTrue(device.wait(Until.findObject(By.desc("浅色预览")), 5000).isSelected)
            shot("07-theme-light")
            device.findObject(By.desc("深色预览")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("深色预览").selected(true)), 8000))
            assertFalse(device.findObject(By.desc("跟随系统")).isChecked)
            shot("08-theme-dark")
            device.findObject(By.desc("跟随系统")).click()
            SystemClock.sleep(700)
            assertTrue(device.findObject(By.desc("跟随系统")).isChecked)
            device.findObject(By.desc("浅色预览")).click()
            SystemClock.sleep(700)
            assertTrue(device.findObject(By.desc("浅色预览")).isSelected)
            assertFalse(device.findObject(By.desc("跟随系统")).isChecked)
        }
    }
}
