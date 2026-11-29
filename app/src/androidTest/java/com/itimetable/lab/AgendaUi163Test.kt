package com.itimetable.lab

import android.graphics.drawable.GradientDrawable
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
import java.time.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class AgendaUi163Test {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    @get:Rule val testName = org.junit.rules.TestName()
    private val prefix = "界面验收·1.6.3·"
    private val keys =
        listOf(
            "currentTable",
            "theme",
            "liquidGlass",
            "reduceMotion",
            "language",
            "languageCode",
            AgendaCompletionRules.MODE_KEY,
            AgendaCompletionRules.RETENTION_KEY,
            "test.scrollRevision",
        )

    private data class Checkpoint(
        val saved: Map<String, String>,
        val events: MutableList<Long> = mutableListOf(),
        val tables: MutableList<Long> = mutableListOf(),
    )

    private val checkpointFile
        get() = File(context.cacheDir, "agenda163-ui-checkpoint.json")

    private lateinit var checkpoint: Checkpoint
    private var idle = 0L
    private var date = LocalDate.now().plusYears(2)
    private val ids = mutableListOf<Long>()

    private fun persist() {
        checkpointFile.writeText(repo.gson.toJson(checkpoint))
    }

    private suspend fun restore(saved: Checkpoint) {
        saved.events.forEach { id ->
            if (repo.dao.agendaEvent(id)?.details?.title?.startsWith(prefix) == true)
                repo.dao.deleteAgendaEvent(id)
        }
        saved.tables.forEach { id ->
            if (repo.dao.table(id)?.name?.startsWith(prefix) == true) {
                repo.dao.deleteTable(id)
                repo.removeSetting("appearanceBefore140.$id")
            }
        }
        keys.forEach { key ->
            saved.saved[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
    }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpointFile.exists())
            restore(repo.gson.fromJson(checkpointFile.readText(), Checkpoint::class.java))
        checkpoint = Checkpoint(repo.settings().filterKeys { it in keys })
        persist()
        idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
        val table =
            repo.dao.insert(
                Table(name = prefix + "课表", startDate = Rules.monday(date).toString(), nodes = 30)
            )
        checkpoint.tables.add(table)
        persist()
        repo.setting("currentTable", "$table")
        repo.setting("theme", "浅色")
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
        repo.setting("languageCode", "zh-CN")
        repo.setting("language", "简体中文")
        repo.setting(AgendaCompletionRules.MODE_KEY, AgendaCompletionRules.KEEP)
        // UI cases must never shorten retention for existing user history.
        repo.setting(AgendaCompletionRules.RETENTION_KEY, "0")
        for (i in 1..4) {
            val id =
                repo.saveAgenda(
                    AgendaDraft(
                        title = prefix + "日程$i",
                        location = if (i == 1) "图书馆" else "",
                        startDate = "$date",
                        endDate = "$date",
                        startTime = "%02d:00".format(8 + i),
                        endTime = "%02d:00".format(9 + i),
                    )
                )
            ids += id
            checkpoint.events.add(id)
            persist()
        }
        ids.takeLast(2).forEach { repo.setAgendaCompleted(it, date, true) }
    }

    @After
    fun cleanup() = runBlocking {
        restore(checkpoint)
        SystemRefresh.update(context)
        checkpointFile.delete()
        Configurator.getInstance().waitForIdleTimeout = idle
    }

    private fun all(view: View): List<View> =
        listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) }
            else emptyList()

    private fun await(label: String, timeout: Long = 10000, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeout
        while (!check() && SystemClock.uptimeMillis() < end) SystemClock.sleep(80)
        assertTrue(label, check())
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
            s.onActivity { a ->
                a.agendaDate = date
                a.screen = "agenda"
                a.render()
                a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            assertNotNull(device.wait(Until.findObject(By.text(prefix + "日程1")), 7000))
            try {
                block(s)
            } catch (failure: Throwable) {
                runCatching {
                    shot("failure-${testName.methodName}")
                    device.dumpWindowHierarchy(
                        File(
                            context.getExternalFilesDir(null),
                            "agenda163-acceptance/failure-${testName.methodName}.xml",
                        )
                    )
                }
                throw failure
            }
        }
    }

    private fun shot(name: String) {
        val dir = File(context.getExternalFilesDir(null), "agenda163-acceptance").apply { mkdirs() }
        SystemClock.sleep(220)
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }

    private fun select(label: String) {
        assertNotNull(device.wait(Until.findObject(By.desc("选择 $label")), 5000))
        device.findObject(By.desc("选择 $label")).click()
    }

    private fun scrollTo(s: ActivityScenario<MainActivity>, label: String) {
        inst.waitForIdleSync()
        s.onActivity { a ->
            val target =
                all(a.root).filterIsInstance<TextView>().first { it.text.toString() == label }
            val xy = IntArray(2)
            target.getLocationOnScreen(xy)
            a.root.findViewWithTag<ScrollView>("page_scroll").scrollBy(0, xy[1] - a.dp(128))
        }
        assertNotNull(label, device.wait(Until.findObject(By.text(label)), 5000))
    }

    @Test
    fun compactCardsCountsImmediateCheckAndMovementAreDynamic() = launch { s ->
        s.onActivity { a ->
            val cards =
                all(a.root).filter { (it.tag as? String)?.startsWith("agenda_card:") == true }
            assertTrue(cards.size >= 4)
            cards
                .filter { (it.tag as String).startsWith("agenda_card:${ids[0]}:") }
                .forEach { assertEquals(a.dp(60), it.height) }
            val counts = a.glassScene.chrome.findViewWithTag<TextView>("agenda_counts")
            assertTrue(counts.text.contains("已完成"))
            val check =
                all(a.root).filterIsInstance<AgendaCheckView>().first {
                    it.contentDescription == "完成日程 ${prefix}日程1"
                }
            check.performClick()
            assertTrue("Check feedback is immediate", check.completed)
        }
        await("Completion saved") {
            runBlocking { repo.dao.agendaCompletion(ids[0], "$date") != null }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("取消完成 ${prefix}日程1")), 6000))
        SystemClock.sleep(450)
        s.onActivity { a ->
            val nodes = all(a.root)
            val completed = nodes.first { it.tag == "agenda_card:${ids[0]}:$date" }
            val pending = nodes.first { it.tag == "agenda_card:${ids[1]}:$date" }
            val p = IntArray(2)
            val c = IntArray(2)
            pending.getLocationOnScreen(p)
            completed.getLocationOnScreen(c)
            assertTrue("Completed cards move below pending cards", c[1] > p[1])
            val surface = (completed as ViewGroup).getChildAt(1)
            assertEquals(
                0xffe8eaee.toInt(),
                (surface.background as GradientDrawable).color!!.defaultColor,
            )
        }
        shot("01-completed-section")
        device.findObject(By.desc("取消完成 ${prefix}日程1")).click()
        await("Undo restores the same occurrence") {
            runBlocking { repo.dao.agendaCompletion(ids[0], "$date") == null }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("完成日程 ${prefix}日程1")), 6000))
    }

    @Test
    fun completedSectionFoldsAndClearRequiresConfirmation() = launch { _ ->
        device.findObject(By.desc("折叠或展开已完成日程")).click()
        assertTrue(device.wait(Until.gone(By.desc("取消完成 ${prefix}日程3")), 5000))
        device.findObject(By.desc("折叠或展开已完成日程")).click()
        assertNotNull(device.wait(Until.findObject(By.desc("取消完成 ${prefix}日程3")), 5000))
        device.findObject(By.desc("清空当天已完成日程")).click()
        assertNotNull(device.wait(Until.findObject(By.text("清空这一天的已完成日程？")), 5000))
        device.findObject(By.text("取消")).click()
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[2]) })
        val clearAgain = device.wait(Until.findObject(By.desc("清空当天已完成日程")), 5000)
        assertNotNull(clearAgain)
        clearAgain.click()
        assertNotNull(device.wait(Until.findObject(By.text("清空这一天的已完成日程？")), 5000))
        val confirm = device.wait(Until.findObject(By.res("android:id/button1")), 5000)
        assertNotNull(confirm)
        confirm.click()
        await("Only completed records cleared") {
            runBlocking {
                repo.dao.agendaEvent(ids[2]) == null && repo.dao.agendaEvent(ids[3]) == null
            }
        }
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[0]) })
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[1]) })
    }

    @Test
    fun leftSwipeDeletesOnlyTheCompletedCard() = launch { s ->
        val check = device.findObject(By.desc("取消完成 ${prefix}日程3"))
        val y = check.visibleCenter.y
        device.swipe(900, y, 780, y, 12)
        SystemClock.sleep(350)
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[2]) })
        s.onActivity { a ->
            val card = all(a.root).first { it.tag == "agenda_card:${ids[2]}:$date" }
            assertEquals(
                0xffe8eaee.toInt(),
                (card.background as GradientDrawable).color!!.defaultColor,
            )
            assertEquals(0f, (card as ViewGroup).getChildAt(1).translationX, .1f)
        }
        device.swipe(900, y, 180, y, 20)
        await("Swiped completed event deleted") {
            runBlocking { repo.dao.agendaEvent(ids[2]) == null }
        }
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[3]) })
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[0]) })
        shot("02-after-swipe")
    }

    @Test
    fun anchoredSettingsMenusCollapseRetentionAndKeepOldHistory() = launch { s ->
        s.onActivity { it.openGlassTab("settings") }
        scrollTo(s, "完成后处理")
        device.findObject(By.text("完成后处理")).click()
        assertNotNull(device.wait(Until.findObject(By.desc("选择 置灰并移至底部")), 5000))
        shot("03-mode-menu")
        select("10 秒后自动删除")
        await("Mode preference saved") {
            runBlocking {
                AgendaCompletionRules.mode(repo.settings()) == AgendaCompletionRules.AUTO
            }
        }
        assertTrue(device.wait(Until.gone(By.text("已完成保留时长")), 6000))
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[2]) })
        device.findObject(By.text("完成后处理")).click()
        select("置灰并移至底部")
        assertNotNull(device.wait(Until.findObject(By.text("已完成保留时长")), 6000))
        scrollTo(s, "已完成保留时长")
        device.findObject(By.text("已完成保留时长")).click()
        assertNotNull(device.wait(Until.findObject(By.desc("选择 次日自动清理")), 5000))
        listOf("次日自动清理", "保留 7 天", "保留 30 天", "永久保留").forEach {
            assertNotNull(device.findObject(By.desc("选择 $it")))
        }
        select("永久保留")
        shot("04-compact-settings")
    }

    @Test
    fun automaticModeHasTriggeredUndoAndPreservesKeptHistory() = launch { s ->
        runBlocking { repo.setting(AgendaCompletionRules.MODE_KEY, AgendaCompletionRules.AUTO) }
        s.onActivity { it.vm.reload() }
        device.findObject(By.desc("完成日程 ${prefix}日程1")).click()
        assertNotNull(device.wait(Until.findObject(By.text("将在 10 秒后删除")), 5000))
        device.findObject(By.text("撤销")).click()
        await("Snackbar undo clears pending deletion") {
            runBlocking { repo.dao.agendaCompletion(ids[0], "$date") == null }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("完成日程 ${prefix}日程1")), 6000))
        device.findObject(By.desc("完成日程 ${prefix}日程1")).click()
        await("Auto record expires", 15000) { runBlocking { repo.dao.agendaEvent(ids[0]) == null } }
        assertNotNull(runBlocking { repo.dao.agendaEvent(ids[2]) })
        assertEquals(
            AgendaCompletionRules.KEEP,
            runBlocking { repo.dao.agendaCompletion(ids[2], "$date")!!.mode },
        )
    }

    @Test
    fun backgroundRefreshDoesNotReplaceAnActiveScrollAndKeepsPosition() {
        runBlocking {
            repeat(22) { i ->
                val id =
                    repo.saveAgenda(
                        AgendaDraft(title = prefix + "滚动$i", startDate = "$date", endDate = "$date")
                    )
                checkpoint.events.add(id)
                persist()
            }
        }
        launch { s ->
            lateinit var original: ScrollView
            s.onActivity { a ->
                original = a.root.findViewWithTag("page_scroll")
                original.fling(a.dp(1200))
                a.vm.change(RefreshScope.NONE) {
                    setting("test.scrollRevision", System.nanoTime().toString())
                }
            }
            SystemClock.sleep(90)
            s.onActivity {
                assertSame(
                    "Native fling is not interrupted by rebuilding the page",
                    original,
                    it.root.findViewWithTag("page_scroll"),
                )
            }
            await("Scrolled content remains away from top") {
                var y = 0
                s.onActivity { y = it.root.findViewWithTag<ScrollView>("page_scroll").scrollY }
                y > 0
            }
            SystemClock.sleep(900)
            s.onActivity {
                assertTrue(it.root.findViewWithTag<ScrollView>("page_scroll").scrollY > 0)
            }
            s.onActivity { it.root.findViewWithTag<ScrollView>("page_scroll").scrollTo(0, 0) }
            device.swipe(540, 1450, 540, 550, 24)
            s.onActivity {
                assertTrue(
                    "A vertical finger gesture scrolls the agenda",
                    it.root.findViewWithTag<ScrollView>("page_scroll").scrollY > 0,
                )
            }
            shot("05-scroll-position")
        }
    }

    @Test
    fun tablePanelAndManagementUseVectorIconsAndCompactMenus() = launch { s ->
        s.onActivity {
            it.openGlassTab("schedule")
            it.showReferenceMore()
        }
        assertNotNull(device.wait(Until.findObject(By.text("返回本周")), 5000))
        assertNotNull(device.findObject(By.text("备份导出")))
        shot("06-timetable-panel")
        device.findObject(By.text("管理")).click()
        assertNotNull(device.wait(Until.findObject(By.text("课表管理")), 5000))
        scrollTo(s, prefix + "课表")
        device.findObject(By.text(prefix + "课表")).click()
        assertNotNull(device.wait(Until.findObject(By.desc("选择 切换到此课表")), 5000))
        select("课表设置")
        assertNotNull(device.wait(Until.findObject(By.text("课表数据")), 5000))
        s.onActivity { it.navigate("tables") }
        s.onActivity { a ->
            val group =
                a.root.findViewWithTag<LinearLayout>(
                    "table_management:${checkpoint.tables.first()}"
                )
            group.getChildAt(2).performClick()
        }
        assertNotNull(device.wait(Until.findObject(By.desc("选择 重命名")), 5000))
        assertNotNull(device.findObject(By.desc("选择 复制课表")))
        assertNotNull(device.findObject(By.desc("选择 删除课表")))
        shot("07-table-actions")
        device.pressBack()
    }
}
