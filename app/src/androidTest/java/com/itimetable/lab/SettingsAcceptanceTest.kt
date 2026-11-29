package com.itimetable.lab

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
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
import java.time.YearMonth
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val device = UiDevice.getInstance(instrumentation)
    private var tableId = 0L
    private var courseId = 0L
    private var previous = emptyMap<String, String>()

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
        repo.setting("reduceTransparency", "false")
        tableId =
            repo.dao.insert(
                Table(
                    name = "分组界面验收",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    nodes = 12,
                )
            )
        val table = repo.dao.tables().first { it.id == tableId }
        repo.saveCourse(
            table,
            CourseDraft(
                "详情验收课程",
                color = "#D8AE52",
                note = "基础备注",
                credit = 2.5,
                meetings = mutableListOf(Meeting(day = 1, room = "A101", teacher = "实验教师")),
            ),
        )
        courseId = repo.dao.courses(tableId).single().course.id
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        repo.removeSettingsWithPrefix("courseNote.$courseId.")
        repo.dao.deleteTable(tableId)
        repo.removeSetting("solidColor.$tableId")
        repo.removeSetting("wallpaper.$tableId")
        listOf("currentTable", "liquidGlass", "reduceMotion", "reduceTransparency").forEach {
            repo.setting(it, previous[it].orEmpty())
        }
    }

    private fun home() {
        assertTrue(device.wait(Until.hasObject(By.desc("日程导航")), 15000))
        SystemClock.sleep(300)
    }

    private fun capture(name: String) {
        val dir = File(context.getExternalFilesDir(null), "settings-acceptance").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    private fun waitFor(check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < until) {
            if (check()) return
            SystemClock.sleep(100)
        }
        assertTrue("Timed out waiting for persistent state", check())
    }

    private fun openSettings() {
        device.findObject(By.desc("全局设置导航")).click()
        assertTrue(device.wait(Until.hasObject(By.text("课表外观")), 5000))
    }

    private fun dismissDetails() {
        device.pressBack()
        if (!device.wait(Until.gone(By.desc("复制课程")), 1500)) device.pressBack()
        assertTrue(device.wait(Until.gone(By.desc("复制课程")), 3000))
    }

    @Test
    fun groupedAppearancePersistsDraggedToggleAndColorWell() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home()
            assertNull(device.findObject(By.desc("课表外观导航")))
            device.findObject(By.desc("日程导航")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("日程日期选择")), 5000))
            openSettings()
            capture("01-inset-settings")
            device.findObject(By.text("课表外观")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("使用纯色背景")), 5000))
            val toggle = device.findObject(By.desc("使用纯色背景"))
            val bounds = toggle.visibleBounds
            val now = SystemClock.uptimeMillis()
            fun pointer(action: Int, x: Float) {
                val event =
                    android.view.MotionEvent.obtain(
                        now,
                        SystemClock.uptimeMillis(),
                        action,
                        x,
                        bounds.centerY().toFloat(),
                        0,
                    )
                instrumentation.sendPointerSync(event)
                event.recycle()
            }
            pointer(android.view.MotionEvent.ACTION_DOWN, (bounds.left + 10).toFloat())
            SystemClock.sleep(170)
            pointer(android.view.MotionEvent.ACTION_MOVE, (bounds.centerX() + 3).toFloat())
            SystemClock.sleep(150)
            capture("02a-liquid-switch-thumb")
            pointer(android.view.MotionEvent.ACTION_MOVE, (bounds.right - 10).toFloat())
            pointer(android.view.MotionEvent.ACTION_UP, (bounds.right - 10).toFloat())
            waitFor { runBlocking { repo.snapshot().style.background == "#FFFFFF" } }
            SystemClock.sleep(450)
            assertTrue(device.findObject(By.desc("使用纯色背景")).isChecked)
            capture("02-appearance-white")
            device.findObject(By.desc("背景颜色颜色选择器")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("颜色十六进制")), 5000))
            capture("03-color-well-picker")
            device.findObject(By.desc("颜色十六进制")).text = "#F4E7FA"
            device.findObject(By.text("确定颜色")).click()
            waitFor { runBlocking { repo.snapshot().style.background == "#F4E7FA" } }
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.desc("使用纯色背景")), 8000))
            scenario.onActivity {
                val preview = it.root.findViewWithTag<FrameLayout>("appearance_preview")
                assertEquals(
                    Color.parseColor("#F4E7FA"),
                    (preview.background as ColorDrawable).color,
                )
            }
            capture("04-appearance-saved")
        }
    }

    @Test
    fun datePillOpensCalendarCancelAndSelectPersist() {
        val original = runBlocking { repo.snapshot().table.startDate }
        val target = LocalDate.parse(original).plusDays(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home()
            openSettings()
            device.findObject(By.text("课表数据")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("第一周的第一天 日期选择")), 5000))
            capture("05-table-data")
            device.findObject(By.desc("第一周的第一天 日期选择")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("下个月")), 5000))
            capture("06-calendar-popover")
            device.findObject(By.desc("下个月")).click()
            val next = YearMonth.from(target).plusMonths(1)
            assertTrue(
                device.wait(Until.hasObject(By.text("${next.year}年${next.monthValue}月")), 3000)
            )
            device.pressBack()
            assertEquals(original, runBlocking { repo.snapshot().table.startDate })
            device.findObject(By.desc("第一周的第一天 日期选择")).click()
            device.wait(Until.findObject(By.desc("选择日期 $target")), 5000).click()
            waitFor { runBlocking { repo.snapshot().table.startDate == target.toString() } }
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.desc("第一周的第一天 日期选择")), 8000))
        }
    }

    @Test
    fun glassCourseDetailsSaveNotesCopyAndConfirmDelete() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home()
            device.wait(Until.findObject(By.textContains("详情验收课程")), 5000).click()
            assertTrue(device.wait(Until.hasObject(By.desc("复制课程")), 5000))
            assertTrue(device.hasObject(By.text("A101")))
            capture("07-glass-course-detail")
            device.findObject(By.desc("课程备注")).text = "本周准备报告"
            dismissDetails()
            waitFor { runBlocking { repo.settings()["courseNote.$courseId.1"] == "本周准备报告" } }
            assertEquals("基础备注", runBlocking { repo.dao.courses(tableId).single().course.note })
            scenario.onActivity {
                it.showCourse(it.data.courses.first { c -> c.course.id == courseId })
            }
            assertTrue(device.wait(Until.hasObject(By.text("所有周")), 5000))
            device.findObject(By.text("所有周")).click()
            assertEquals("基础备注", device.findObject(By.desc("课程备注")).text)
            device.findObject(By.desc("课程备注")).text = "全学期提示"
            dismissDetails()
            waitFor { runBlocking { repo.dao.courses(tableId).single().course.note == "全学期提示" } }
            scenario.onActivity {
                it.showCourse(it.data.courses.first { c -> c.course.id == courseId })
            }
            device.wait(Until.findObject(By.desc("复制课程")), 5000).click()
            waitFor { runBlocking { repo.dao.courses(tableId).size == 2 } }
            scenario.onActivity {
                it.showCourse(it.data.courses.first { c -> c.course.id == courseId })
            }
            device.wait(Until.findObject(By.desc("删除课程")), 5000).click()
            assertTrue(device.wait(Until.hasObject(By.text("删除课程？")), 3000))
            device.findObject(By.text("取消")).click()
            assertEquals(2, runBlocking { repo.dao.courses(tableId).size })
            device.wait(Until.findObject(By.desc("删除课程")), 3000).click()
            device.wait(Until.findObject(By.text("删除")), 3000).click()
            waitFor { runBlocking { repo.dao.courses(tableId).size == 1 } }
            val copied = runBlocking { repo.dao.courses(tableId).single().course }
            assertTrue(copied.name.endsWith("（副本）"))
            assertEquals("全学期提示", copied.note)
            waitFor {
                runBlocking { repo.settings().keys.none { it.startsWith("courseNote.$courseId.") } }
            }
        }
    }
}
