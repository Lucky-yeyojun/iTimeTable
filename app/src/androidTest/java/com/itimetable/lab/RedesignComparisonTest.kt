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
class RedesignComparisonTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var tableId = 0L
    private var previous = emptyMap<String, String>()
    private val phase =
        InstrumentationRegistry.getArguments().getString("comparisonPhase", "after")!!

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
        tableId =
            repo.dao.insert(
                Table(name = "界面对照课表", startDate = Rules.monday(LocalDate.now()).toString())
            )
        val table = repo.dao.tables().first { it.id == tableId }
        for ((day, name) in listOf(1 to "交互设计", 3 to "线性代数", 5 to "大学英语")) repo.saveCourse(
            table,
            CourseDraft(
                name,
                color = Transfer.palette[day],
                meetings =
                    mutableListOf(
                        Meeting(
                            day = day,
                            startNode = day,
                            step = 2,
                            room = "A${100+day}",
                            teacher = "实验教师",
                        )
                    ),
            ),
        )
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        repo.dao.deleteTable(tableId)
        for (key in listOf("currentTable", "liquidGlass", "reduceMotion", "theme")) previous[key]
            ?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
    }

    private fun shot(name: String) {
        SystemClock.sleep(550)
        val dir = File(context.getExternalFilesDir(null), "redesign-$phase").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    @Test
    fun captureMatchedPages() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 15000))
            shot("01-schedule")
            scenario.onActivity {
                it.editingId = 0
                it.draft =
                    CourseDraft(
                        "交互设计实验",
                        color = Transfer.palette[3],
                        meetings =
                            mutableListOf(Meeting(day = 3, startNode = 7, step = 2, endWeek = 20)),
                    )
                it.navigate("editor")
            }
            assertTrue(device.wait(Until.hasObject(By.text("保存")), 5000))
            shot("02-editor")
            scenario.onActivity { it.chooseNodes(it.draft.meetings.first()) {} }
            shot("03-periods")
            device.pressBack()
            scenario.onActivity { it.chooseWeeks(it.draft.meetings.first()) {} }
            shot("04-weeks")
            device.pressBack()
            scenario.onActivity {
                it.screen = "settings"
                it.history.clear()
                it.render()
            }
            val theme = device.wait(Until.findObject(By.text("显示主题")), 5000)
            if (theme != null) theme.click()
            else
                device
                    .findObject(By.clazz("android.widget.ScrollView"))
                    .scrollUntil(Direction.DOWN, Until.findObject(By.text("显示主题")))!!
                    .click()
            shot("05-theme")
            device.pressBack()
            for ((route, name) in
                listOf(
                    "times" to "06-times",
                    "import" to "07-import",
                    "schools" to "08-schools",
                    "widget" to "09-widgets",
                    "help" to "10-help",
                    "about" to "11-about",
                )) {
                scenario.onActivity {
                    it.screen = route
                    it.history.clear()
                    it.render()
                }
                shot(name)
            }
        }
    }
}
