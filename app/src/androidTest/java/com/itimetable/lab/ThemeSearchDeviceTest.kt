package com.itimetable.lab

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.Table
import com.itimetable.lab.ui.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class ThemeSearchDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val keys =
        setOf("theme", "liquidGlass", "reduceTransparency", "reduceMotion", "currentTable")

    private data class Saved(val settings: Map<String, String>, var table: Long = 0)

    private lateinit var saved: Saved
    private val checkpoint
        get() = File(context.cacheDir, "theme-search-checkpoint.json")

    private var idle = 0L

    private fun persist() = checkpoint.writeText(repo.gson.toJson(saved))

    private suspend fun restore(value: Saved) {
        if (repo.dao.table(value.table)?.name == "主题体验示例") repo.dao.deleteTable(value.table)
        keys.forEach { key ->
            value.settings[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
    }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists())
            restore(repo.gson.fromJson(checkpoint.readText(), Saved::class.java))
        saved = Saved(repo.settings().filterKeys { it in keys })
        persist()
        saved.table = repo.dao.insert(Table(name = "主题体验示例"))
        persist()
        repo.setting("currentTable", saved.table.toString())
        repo.setting("theme", "浅色")
        repo.setting("liquidGlass", "true")
        repo.setting("reduceTransparency", "false")
        repo.setting("reduceMotion", "false")
        idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
    }

    @After
    fun cleanup() = runBlocking {
        inst.runOnMainSync {
            androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                .filterIsInstance<QuickAgendaActivity>()
                .forEach { it.finishAndRemoveTask() }
        }
        restore(saved)
        checkpoint.delete()
        Configurator.getInstance().waitForIdleTimeout = idle
    }

    private fun all(v: View): List<View> =
        listOf(v) +
            if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else emptyList()

    private fun await(label: String, action: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 15000
        while (
            !runCatching(action).getOrDefault(false) && SystemClock.uptimeMillis() < end
        ) SystemClock.sleep(60)
        assertTrue(label, action())
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            await("Synthetic table ready") {
                var ok = false
                s.onActivity {
                    ok = runCatching { it.data.table.id == saved.table }.getOrDefault(false)
                }
                ok
            }
            block(s)
        }
    }

    private fun shot(name: String) {
        inst.waitForIdleSync()
        SystemClock.sleep(250)
        val folder =
            File(context.getExternalFilesDir(null), "theme-search-acceptance").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(folder, "$name.png")))
    }

    @Test
    fun searchFindsNestedSettingOpensItsPageAndRestoresAfterRecreation() = launch { s ->
        s.onActivity { a ->
            a.navigate("settings")
            a.glassScene.chrome.findViewWithTag<EditText>("settings_search").setText("午休")
        }
        assertNotNull(device.wait(Until.findObject(By.text("课程时间与课间设置")), 5000))
        shot("search-lunch")
        s.recreate()
        await("Search survives recreation") {
            var ok = false
            s.onActivity {
                ok =
                    it.settingsQuery == "午休" &&
                        it.root.findViewWithTag<View>("settings_result_breaks") != null
            }
            ok
        }
        s.onActivity {
            it.root.findViewWithTag<View>("settings_result_breaks").performClick()
            assertEquals("times", it.screen)
        }
        assertNotNull(device.wait(Until.findObject(By.text("课程时间与课间设置")), 5000))
        s.onActivity {
            it.back()
            assertEquals("settings", it.screen)
            assertEquals("午休", it.settingsQuery)
        }
        s.onActivity { a ->
            a.glassScene.chrome
                .findViewWithTag<EditText>("settings_search")
                .setText("no-such-setting-12345")
        }
        assertNotNull(device.wait(Until.findObject(By.text("没有匹配的设置")), 5000))
        device.findObject(By.desc("清除搜索")).click()
        s.onActivity {
            assertEquals("", it.settingsQuery)
            assertNotNull(it.root.findViewWithTag<View>("settings_content"))
        }
    }

    @Test
    fun typingKeepsFocusAcrossRefreshAndBackRetainsTheQuery() = launch { s ->
        s.onActivity { a ->
            a.navigate("settings")
            val field = a.glassScene.chrome.findViewWithTag<EditText>("settings_search")
            assertFalse("Search does not steal focus on entry", field.hasFocus())
            field.requestFocus()
            field.setText("主题")
            a.render()
            val restored = a.glassScene.chrome.findViewWithTag<EditText>("settings_search")
            assertTrue("Background render retains the input focus", restored.hasFocus())
            assertEquals("主题", restored.text.toString())
            a.back()
            assertEquals("settings", a.screen)
            assertEquals("主题", a.settingsQuery)
            assertFalse(restored.hasFocus())
        }
    }

    @Test
    fun searchStaysFixedDuringScrollingAndMovesAboveIme() = launch { s ->
        var top = 0
        s.onActivity { a -> a.navigate("settings") }
        inst.waitForIdleSync()
        s.onActivity { a ->
            val field = a.glassScene.chrome.findViewWithTag<View>("settings_search_surface")
            top = IntArray(2).also { field.getLocationOnScreen(it) }[1]
            a.root.findViewWithTag<ScrollView>("page_scroll").scrollTo(0, 10000)
        }
        inst.waitForIdleSync()
        s.onActivity { a ->
            val field = a.glassScene.chrome.findViewWithTag<View>("settings_search_surface")
            assertEquals(top, IntArray(2).also { field.getLocationOnScreen(it) }[1])
            val insets =
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.systemBars(), a.systemBarInsets)
                    .setInsets(
                        WindowInsetsCompat.Type.ime(),
                        androidx.core.graphics.Insets.of(0, 0, 0, 720),
                    )
                    .build()
            ViewCompat.dispatchApplyWindowInsets(a.glassScene, insets)
        }
        inst.waitForIdleSync()
        s.onActivity { a ->
            val field = a.glassScene.chrome.findViewWithTag<View>("settings_search_surface")
            val rect = Rect()
            assertTrue(field.getGlobalVisibleRect(rect))
            assertTrue(
                "Search remains above the controlled IME",
                rect.bottom <= a.resources.displayMetrics.heightPixels - 720,
            )
            assertEquals(View.GONE, a.glassScene.dock.visibility)
            ViewCompat.dispatchApplyWindowInsets(
                a.glassScene,
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.systemBars(), a.systemBarInsets)
                    .build(),
            )
        }
    }

    @Test
    fun darkBackButtonsAndChoiceMenuUseReadableMaterialTone() {
        runBlocking { repo.setting("theme", "深色") }
        launch { s ->
            s.onActivity { it.navigate("settings") }
            inst.waitForIdleSync()
            s.onActivity { a ->
                val back = a.glassScene.chrome.findViewWithTag<ImageButton>("page_back")
                val panel = back.parent as GlassPanel
                assertFalse(panel.adaptsToBackdrop)
                assertTrue(ColorUtils.calculateLuminance(back.imageTintList!!.defaultColor) > .7)
                a.choiceMenu(back, listOf("置灰并移至底部", "10 秒后自动删除"), 0) {}
            }
            shot("dark-menu")
            s.onActivity { a ->
                val root = a.datePopover!!.contentView
                val label =
                    all(root).filterIsInstance<TextView>().first { it.text.toString() == "置灰并移至底部" }
                assertTrue(ColorUtils.calculateLuminance(label.currentTextColor) > .5)
                a.datePopover!!.dismiss()
            }
        }
    }

    @Test
    fun confirmationDialogsUseSharedGlassAndKeepCancelAndConfirmActions() = launch { s ->
        var dialog: AlertDialog? = null
        var accepted = false
        s.onActivity { a ->
            dialog =
                LabDialogBuilder(a)
                    .setTitle("确认清空？")
                    .setMessage("仅操作此示例。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认") { _, _ -> accepted = true }
                    .show()
        }
        inst.waitForIdleSync()
        s.onActivity {
            assertTrue(all(dialog!!.window!!.decorView).any { it is GlassPanel })
            assertFalse(accepted)
        }
        shot("confirmation-light")
        device.findObject(By.text("取消")).click()
        s.onActivity {
            assertFalse(accepted)
            assertFalse(dialog!!.isShowing)
        }
        s.onActivity { a ->
            dialog =
                LabDialogBuilder(a)
                    .setTitle("确认清空？")
                    .setPositiveButton("确认") { _, _ -> accepted = true }
                    .show()
        }
        device.findObject(By.text("确认")).click()
        await("Confirmation action delivered") {
            var value = false
            inst.runOnMainSync { value = accepted }
            value
        }
    }

    @Test
    fun darkDiscardConfirmationKeepsUnsavedCourseDraft() {
        runBlocking { repo.setting("theme", "深色") }
        launch { s ->
            s.onActivity { it.newCourse() }
            assertNotNull(device.wait(Until.findObject(By.desc("课程名称")), 5000))
            device.findObject(By.desc("课程名称")).text = "取消不丢失草稿"
            device.findObject(By.desc("关闭课程表单")).click()
            assertNotNull(device.wait(Until.findObject(By.text("继续编辑")), 5000))
            shot("confirmation-dark")
            inst.runOnMainSync {
                assertTrue(
                    WindowInspector.getGlobalWindowViews().any { root ->
                        all(root).any { it is GlassPanel && it.tag == "glass_surface" }
                    }
                )
            }
            device.findObject(By.text("继续编辑")).click()
            assertEquals("取消不丢失草稿", device.wait(Until.findObject(By.desc("课程名称")), 5000)!!.text)
            device.findObject(By.desc("关闭课程表单")).click()
            device.findObject(By.text("放弃并关闭")).click()
        }
    }

    @Test
    fun reducedTransparencyAndGlassOffKeepDialogsReadable() {
        runBlocking { repo.setting("reduceTransparency", "true") }
        launch { s ->
            var dialog: AlertDialog? = null
            s.onActivity { a ->
                dialog = LabDialogBuilder(a).setTitle("减少透明度").setPositiveButton("确定", null).show()
            }
            s.onActivity {
                assertTrue(
                    all(dialog!!.window!!.decorView)
                        .filterIsInstance<GlassPanel>()
                        .single()
                        .scene
                        .reducedTransparency
                )
                dialog!!.dismiss()
            }
        }
        runBlocking { repo.setting("liquidGlass", "false") }
        launch { s ->
            s.onActivity { a ->
                val d = LabDialogBuilder(a).setTitle("清晰显示").setPositiveButton("确定", null).show()
                assertFalse(all(d.window!!.decorView).any { it is GlassPanel })
                d.dismiss()
            }
        }
    }

    @Test
    fun widgetTableChooserUsesCompactTriggerAndCanCancel() {
        ActivityScenario.launch<WidgetConfigActivity>(
                Intent(context, WidgetConfigActivity::class.java)
                    .putExtra(
                        "pinProvider",
                        com.itimetable.lab.integration.WeekWidget::class.java.name,
                    )
            )
            .use {
                assertNotNull(device.wait(Until.findObject(By.desc("选择绑定课表")), 15000))
                device.findObject(By.desc("选择绑定课表")).click()
                assertNotNull(device.wait(Until.findObject(By.text("取消")), 5000))
                shot("widget-table-choice")
                device.findObject(By.text("取消")).click()
                assertNotNull(device.wait(Until.findObject(By.desc("选择绑定课表")), 5000))
            }
    }

    @Test
    fun sharedMaterialGalleryCoversFormsTimePlanAndDesktopChoices() {
        for (dark in listOf(false, true)) {
            runBlocking { repo.setting("theme", if (dark) "深色" else "浅色") }
            val tone = if (dark) "dark" else "light"
            launch { s ->
                await("Theme ready for gallery") {
                    var ready = false
                    s.onActivity { ready = it.darkTheme() == dark }
                    ready
                }
                s.onActivity { it.newCourse() }
                assertNotNull(device.wait(Until.findObject(By.desc("课程名称")), 5000))
                shot("course-editor-$tone")
                s.onActivity { a ->
                    assertTrue(
                        all(a.editorSheet!!.window!!.decorView).filterIsInstance<GlassPanel>().any {
                            it.frosted
                        }
                    )
                    a.editorSheet!!.dismiss()
                    a.newAgenda()
                }
                assertNotNull(device.wait(Until.findObject(By.desc("日程名称")), 5000))
                shot("agenda-editor-$tone")
                s.onActivity { a ->
                    a.agendaSheet!!.dismiss()
                    a.navigate("times")
                    a.showTimePlanEditor(
                        a.data.timeTables.first { it.id == a.data.table.timeTableId }
                    )
                }
                assertNotNull(device.wait(Until.findObject(By.desc("关闭课程时间与课间设置")), 5000))
                shot("time-plan-$tone")
                device.findObject(By.desc("关闭课程时间与课间设置")).click()
            }
            device.pressHome()
            context.startActivity(
                Intent(context, QuickAgendaActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            assertNotNull(device.wait(Until.findObject(By.desc("重复")), 15000))
            inst.runOnMainSync {
                val root =
                    WindowInspector.getGlobalWindowViews().first {
                        it.findViewWithTag<View>("quick_fields") != null
                    }
                val fields = root.findViewWithTag<View>("quick_fields")
                val dates = root.findViewWithTag<View>("quick_dates")
                val options = root.findViewWithTag<View>("quick_options")
                assertEquals(context.dp(12), dates.top - fields.bottom)
                assertEquals(context.dp(12), options.top - dates.bottom)
                all(root)
                    .filterIsInstance<TextView>()
                    .filter { it.contentDescription?.toString()?.contains("时间选择") == true }
                    .forEach {
                        assertTrue(
                            "Compact visual keeps a full touch target",
                            it.height >= context.dp(48),
                        )
                    }
            }
            device.findObject(By.desc("重复")).click()
            assertNotNull(device.wait(Until.findObject(By.text("每天")), 5000))
            shot("desktop-repeat-$tone")
            inst.runOnMainSync {
                val item =
                    WindowInspector.getGlobalWindowViews()
                        .flatMap { all(it) }
                        .filterIsInstance<CheckedTextView>()
                        .first { it.text.toString() == "每天" }
                assertTrue(
                    "Choice labels stay compact",
                    item.textSize / item.resources.displayMetrics.scaledDensity <= 16f,
                )
                assertTrue("Choice rows remain easy to activate", item.height >= context.dp(48))
                assertTrue(
                    WindowInspector.getGlobalWindowViews().any { root ->
                        all(root).filterIsInstance<GlassPanel>().any {
                            it.tag == "glass_surface" && it.frosted && it.refractionStrength == 0f
                        }
                    }
                )
            }
            device.pressBack()
            device.findObject(By.desc("取消新建日程")).click()
            assertTrue(device.wait(Until.gone(By.desc("取消新建日程")), 5000))
        }
    }

    @Test
    fun discreteFeedbackIsThrottledAndProgrammaticToggleDoesNotNotify() {
        inst.runOnMainSync {
            val events = mutableListOf<Int>()
            val view =
                object : View(context) {
                    override fun performHapticFeedback(constant: Int): Boolean {
                        events += constant
                        return true
                    }
                }
            view.actionTick()
            view.actionTick()
            assertEquals(1, events.size)
            assertEquals(android.view.HapticFeedbackConstants.CONFIRM, events.single())
            var changes = 0
            val toggle = IosToggle(context).apply { onCheckedChange = { changes++ } }
            toggle.isChecked = true
            assertEquals(0, changes)
            toggle.performClick()
            assertEquals(1, changes)
        }
    }
}
