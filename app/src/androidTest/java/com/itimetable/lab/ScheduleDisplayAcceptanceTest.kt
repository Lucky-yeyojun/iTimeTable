package com.itimetable.lab

import android.graphics.Point
import android.os.SystemClock
import android.view.View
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
class ScheduleDisplayAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var tableId = 0L
    private var timeId = 0L
    private var previous = emptyMap<String, String>()
    private val targetDay = if (LocalDate.now().dayOfWeek.value == 1) 2 else 1
    private val otherDay = targetDay % 7 + 1
    private val emptyDay = (targetDay + 2) % 7 + 1
    private val date
        get() = Rules.courseDate(Rules.monday(LocalDate.now()).toString(), 1, targetDay)

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
        timeId =
            repo.dao.insert(
                TimeTable(
                    name = "显示验收作息",
                    timesJson =
                        repo.encodeTimes(listOf("08:00" to "08:50", "" to "", "10:10" to "11:00")),
                )
            )
        tableId =
            repo.dao.insert(
                Table(
                    name = "显示与日期验收",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    timeTableId = timeId,
                )
            )
        val table = repo.dao.tables().first { it.id == tableId }
        repo.saveCourse(
            table,
            CourseDraft(
                "日期验收课程",
                color = "#7B8BE1",
                meetings =
                    mutableListOf(
                        Meeting(day = otherDay, startNode = 1, step = 1, room = "首段教室"),
                        Meeting(
                            day = targetDay,
                            startNode = 3,
                            step = 1,
                            room = "所选教室",
                            teacher = "实验教师",
                        ),
                    ),
            ),
        )
        repo.saveCourse(
            table,
            CourseDraft(
                "隔周验收课程",
                color = "#6BB8B3",
                meetings =
                    mutableListOf(Meeting(day = targetDay, startNode = 1, step = 1, type = 2)),
            ),
        )
        repo.saveCourse(
            table,
            CourseDraft(
                "无作息课程",
                color = "#ED9C96",
                meetings =
                    mutableListOf(
                        Meeting(
                            day = targetDay,
                            startNode = 15,
                            step = 1,
                            ownTime = true,
                            startTime = "18:00",
                            endTime = "18:50",
                        )
                    ),
            ),
        )
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        repo.dao.deleteTable(tableId)
        repo.dao.deleteTimeTable(timeId)
        for (key in listOf("currentTable", "liquidGlass", "reduceMotion")) {
            previous[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
    }

    private fun home() {
        assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 15000))
        SystemClock.sleep(350)
    }

    private fun capture(name: String) {
        val dir = File(context.getExternalFilesDir(null), "display-acceptance").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    private fun waitFor(check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < until) {
            if (check()) return
            SystemClock.sleep(100)
        }
        assertTrue("Timed out waiting for state", check())
    }

    @Test
    fun visibilitySettingsTrimTailAndKeepIntermediatePeriods() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home()
            assertNotNull(device.findObject(By.descContains("隔周验收课程")))
            device.findObject(By.desc("全局设置导航")).click()
            device.wait(Until.findObject(By.text("课程显示")), 5000).click()
            device.wait(Until.findObject(By.desc("显示非本周课程")), 5000).click()
            waitFor { runBlocking { !repo.snapshot().style.showOtherWeekCourse } }
            SystemClock.sleep(450)
            device.findObject(By.desc("隐藏最晚课程后的空白区域")).click()
            waitFor { runBlocking { repo.snapshot().style.hideUntimedRows } }
            SystemClock.sleep(450)
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.desc("隐藏最晚课程后的空白区域")), 8000))
            assertTrue(device.findObject(By.desc("隐藏最晚课程后的空白区域")).isChecked)
            assertFalse(device.findObject(By.desc("显示非本周课程")).isChecked)
            capture("01-visibility-settings")
            device.findObject(By.desc("返回")).click()
            device.findObject(By.desc("课表导航")).click()
            assertTrue(device.wait(Until.hasObject(By.descContains("日期验收课程")), 5000))
            assertNull(device.findObject(By.descContains("隔周验收课程")))
            scenario.onActivity {
                assertNotNull(it.root.findViewWithTag<View>("period_1"))
                assertNotNull(it.root.findViewWithTag<View>("period_3"))
                assertNotNull(it.root.findViewWithTag<View>("period_15"))
                assertEquals(View.VISIBLE, it.root.findViewWithTag<View>("period_2").visibility)
                assertEquals(View.GONE, it.root.findViewWithTag<View>("period_20").visibility)
            }
            capture("02-compact-schedule")
            scenario.onActivity {
                it.root
                    .findViewWithTag<ScheduleView>("schedule_view")
                    .scroll
                    .fullScroll(View.FOCUS_DOWN)
            }
            assertTrue(device.wait(Until.hasObject(By.descContains("无作息课程")), 5000))
            capture("06-tail-preserves-middle")
            scenario.onActivity {
                it.root
                    .findViewWithTag<ScheduleView>("schedule_view")
                    .scroll
                    .fullScroll(View.FOCUS_UP)
            }
            SystemClock.sleep(350)
            val point = Point()
            scenario.onActivity {
                val column = it.root.findViewWithTag<FrameLayout>("day_column_$emptyDay")
                val p = IntArray(2)
                column.getLocationOnScreen(p)
                point.set(
                    p[0] + column.width / 2,
                    p[1] + it.dp(it.data.style.itemHeight + 2) * 5 / 2,
                )
            }
            device.click(point.x, point.y)
            device.wait(Until.findObject(By.descContains("创建选中课程")), 5000).click()
            assertTrue(device.wait(Until.hasObject(By.text("保存")), 5000))
            scenario.onActivity {
                assertEquals(emptyDay, it.draft.meetings.first().day)
                assertEquals(3, it.draft.meetings.first().startNode)
                assertEquals(20, it.data.table.nodes)
            }
        }
    }

    @Test
    fun dateColumnsOpenOtherDayFocusCorrectSessionAndPreserveAllOnCopy() {
        runBlocking {
            val table = repo.snapshot().table
            repo.dao.update(
                table.copy(
                    styleJson =
                        repo.gson.toJson(Style(hideUntimedRows = true, showOtherWeekCourse = false))
                )
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home()
            device.findObject(By.desc("${date}，周${Rules.dayNames[targetDay - 1]}")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("当天课程 $date")), 5000))
            assertNotNull(device.findObject(By.text("日期验收课程")))
            assertNotNull(device.findObject(By.text("无作息课程")))
            assertNull(device.findObject(By.text("隔周验收课程")))
            capture("03-selected-day")
            device.findObject(By.desc("$date 日期验收课程 第3至3节")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("复制课程")), 5000))
            assertNotNull(device.findObject(By.text("所选教室")))
            assertNull(device.findObject(By.text("首段教室")))
            capture("04-focused-session")
            device.findObject(By.desc("复制课程")).click()
            waitFor {
                runBlocking { repo.dao.courses(tableId).any { it.course.name == "日期验收课程（副本）" } }
            }
            assertEquals(
                2,
                runBlocking {
                    repo.dao
                        .courses(tableId)
                        .single { it.course.name == "日期验收课程（副本）" }
                        .sessions
                        .size
                },
            )
            scenario.recreate()
            home()
            scenario.onActivity {
                assertEquals(date, it.selectedDate)
                assertTrue(it.root.findViewWithTag<View>("date_header_$date").isSelected)
            }
            val emptyDate = Rules.courseDate(Rules.monday(LocalDate.now()).toString(), 1, emptyDay)
            device.findObject(By.desc("${emptyDate}，周${Rules.dayNames[emptyDay - 1]}")).click()
            assertTrue(device.wait(Until.hasObject(By.text("当天没有课程")), 5000))
            capture("05-empty-day")
            device.findObject(By.text("添加当天课程")).click()
            assertTrue(device.wait(Until.hasObject(By.text("保存")), 5000))
            scenario.onActivity { assertEquals(emptyDay, it.draft.meetings.first().day) }
        }
    }
}
