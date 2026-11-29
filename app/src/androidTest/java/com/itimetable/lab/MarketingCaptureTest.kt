package com.itimetable.lab

import android.os.SystemClock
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
class MarketingCaptureTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var tableId = 0L
    private var previous = emptyMap<String, String>()

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("theme", "浅色")
        repo.setting("reduceMotion", "false")
        tableId =
            repo.dao.insert(
                Table(
                    name = "我的课表",
                    startDate = Rules.monday(LocalDate.now()).minusWeeks(12).toString(),
                    styleJson =
                        repo.gson.toJson(
                            Style(
                                itemHeight = 47,
                                itemTextSize = 12,
                                itemAlpha = 88,
                                showTeacher = false,
                                hideUntimedRows = true,
                            )
                        ),
                )
            )
        val table = repo.dao.tables().first { it.id == tableId }
        val examples =
            listOf(
                Triple(
                    "新时代中国特色社会主义理论与实践研究",
                    Meeting(day = 1, startNode = 5, step = 4, room = "B100"),
                    "#A58AE8",
                ),
                Triple("矩阵理论", Meeting(day = 3, startNode = 1, step = 3, room = "D200"), "#4F8DF7"),
                Triple(
                    "最优控制与状态估计",
                    Meeting(day = 4, startNode = 1, step = 4, room = "B200"),
                    "#2EBFBC",
                ),
                Triple(
                    "学术英语（读写）",
                    Meeting(day = 4, startNode = 5, step = 2, room = "E413"),
                    "#F3A535",
                ),
                Triple(
                    "数理统计方法",
                    Meeting(day = 5, startNode = 1, step = 2, room = "B101"),
                    "#E0CB35",
                ),
                Triple(
                    "智能优化计算",
                    Meeting(day = 5, startNode = 5, step = 4, room = "B204"),
                    "#459DE4",
                ),
            )
        for ((name, m, color) in examples) repo.saveCourse(
            table,
            CourseDraft(
                name,
                color = color,
                meetings = mutableListOf(m.copy(startWeek = 11, endWeek = 18, teacher = "示例教师")),
            ),
        )
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        if (tableId != 0L) repo.dao.deleteTable(tableId)
        for (key in listOf("currentTable", "liquidGlass", "theme", "reduceMotion")) previous[key]
            ?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
    }

    private fun shot(name: String) {
        SystemClock.sleep(700)
        val folder = File(context.getExternalFilesDir(null), "marketing").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(folder, "$name.png")))
    }

    @Test
    fun capturePublicPreviews() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 15000))
            shot("schedule")
            s.onActivity { it.showCourse(it.data.courses.first { c -> c.course.name == "数理统计方法" }) }
            shot("details")
            device.pressBack()
            s.onActivity {
                it.draft =
                    CourseDraft(
                        "交互设计",
                        color = "#FF2D65",
                        meetings =
                            mutableListOf(
                                Meeting(
                                    day = 3,
                                    startNode = 7,
                                    step = 2,
                                    startWeek = 11,
                                    endWeek = 18,
                                )
                            ),
                    )
                it.editingId = 0
                it.navigate("editor")
            }
            shot("editor")
            s.onActivity { it.chooseWeeks(it.draft.meetings.first()) {} }
            shot("weeks")
            device.pressBack()
            s.onActivity {
                it.screen = "appearance"
                it.history.clear()
                it.render()
            }
            shot("appearance")
            s.onActivity {
                it.screen = "settings"
                it.render()
                it.showThemePicker()
            }
            shot("theme")
            device.findObject(By.desc("深色预览")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("深色预览").selected(true)), 8000))
            shot("theme-dark")
            device.pressBack()
            s.onActivity {
                it.screen = "schedule"
                it.history.clear()
                it.render()
            }
            shot("schedule-dark")
        }
    }
}
