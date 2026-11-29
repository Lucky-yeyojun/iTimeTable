package com.itimetable.lab

import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.Table
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.*
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlassAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val device = UiDevice.getInstance(instrumentation)
    private var previous = emptyMap<String, String>()
    private var tableId = 0L
    private val keys = listOf("currentTable", "liquidGlass", "reduceTransparency", "reduceMotion")

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("reduceTransparency", "false")
        repo.setting("reduceMotion", "false")
        tableId =
            repo.dao.insert(
                Table(
                    name = "玻璃材质验收",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    nodes = 12,
                )
            )
        val table = repo.dao.tables().first { it.id == tableId }
        val names = listOf("高等数学", "大学英语", "程序设计", "线性代数", "大学物理", "设计基础")
        val colors = listOf("#7B8BE1", "#ED9C96", "#6BB8B3", "#BE96CE", "#91ADCE", "#D5AA70")
        names.forEachIndexed { i, name ->
            repo.saveCourse(
                table,
                CourseDraft(
                    name,
                    color = colors[i],
                    meetings =
                        mutableListOf(
                            Meeting(
                                day = i % 5 + 1,
                                startNode = if (i < 3) 1 else 4,
                                step = 2,
                                room = "教学楼 ${101 + i}",
                                teacher = "实验教师",
                            )
                        ),
                ),
            )
        }
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        repo.dao.deleteTable(tableId)
        keys.forEach { repo.setting(it, previous[it].orEmpty()) }
    }

    private fun awaitHome() {
        assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 15000))
        SystemClock.sleep(400)
    }

    private fun capture(name: String): Bitmap {
        val directory =
            File(context.getExternalFilesDir(null), "glass-acceptance").apply { mkdirs() }
        val file = File(directory, "$name.png")
        assertTrue(device.takeScreenshot(file))
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    @org.junit.Ignore("设备布局检查按用户要求暂停")
    @Test
    fun compactWindowKeepsSystemBarsContinuousAndPreservesInputOnImeInsets() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            var statusBottom = 0
            scenario.onActivity { activity ->
                val header =
                    activity.glassScene.chrome.findViewWithTag<View>("schedule_floating_header")
                val headerBounds = Rect()
                val navigationBounds = Rect()
                val origin = IntArray(2)
                activity.root.getLocationOnScreen(origin)
                assertEquals(
                    "The content background must extend under the status bar",
                    0,
                    origin[1],
                )
                header.getGlobalVisibleRect(headerBounds)
                activity.glassScene.tabs!!.getGlobalVisibleRect(navigationBounds)
                statusBottom = activity.systemBarInsets.top
                assertTrue("Header must stay below system icons", headerBounds.top >= statusBottom)
                assertTrue(
                    "Header must be shorter than the first glass version",
                    headerBounds.height() < activity.dp(76),
                )
                assertTrue(
                    "Navigation must be shorter than the first glass version",
                    navigationBounds.height() < activity.dp(66),
                )
                assertTrue(
                    navigationBounds.bottom <=
                        activity.glassScene.height - activity.systemBarInsets.bottom
                )
                val today =
                    activity.root.findViewWithTag<android.widget.TextView>(
                        "day_number_${LocalDate.now()}"
                    )
                assertEquals(LocalDate.now().dayOfMonth.toString(), today.text.toString())
            }
            val screenshot = capture("09-compact-continuous-window")
            if (statusBottom > 3) {
                val x = screenshot.width - 3
                val upper = screenshot.getPixel(x, statusBottom - 2)
                val lower = screenshot.getPixel(x, statusBottom + 2)
                val difference =
                    abs(Color.red(upper) - Color.red(lower)) +
                        abs(Color.green(upper) - Color.green(lower)) +
                        abs(Color.blue(upper) - Color.blue(lower))
                assertTrue(
                    "Status bar and content must share a continuous background, difference=$difference",
                    difference <= 6,
                )
            }
            screenshot.recycle()
            device.findObject(By.desc("添加课程")).click()
            assertTrue(device.wait(Until.hasObject(By.text("保存")), 5000))
            device.findObject(By.clazz("android.widget.EditText")).text = "边距输入验收"
            scenario.onActivity { activity ->
                val editor =
                    activity.editorSheet!!.findViewById<android.widget.EditText>(R.id.et_name)!!
                val current =
                    androidx.core.view.ViewCompat.getRootWindowInsets(activity.glassScene)!!
                val ime =
                    androidx.core.view.WindowInsetsCompat.Builder(current)
                        .setInsets(
                            androidx.core.view.WindowInsetsCompat.Type.ime(),
                            androidx.core.graphics.Insets.of(0, 0, 0, activity.dp(220)),
                        )
                        .build()
                androidx.core.view.ViewCompat.dispatchApplyWindowInsets(activity.glassScene, ime)
                assertSame(
                    "IME inset changes must not rebuild the editor",
                    editor,
                    activity.editorSheet!!.findViewById(R.id.et_name),
                )
                assertEquals("边距输入验收", editor.text.toString())
                androidx.core.view.ViewCompat.dispatchApplyWindowInsets(
                    activity.glassScene,
                    current,
                )
            }
        }
    }

    @Test
    fun continuousWeekSlidersSelectBoundsAndSupportAccessibility() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            scenario.onActivity {
                it.selectedWeek = 11
                it.render()
            }
            device.findObject(By.desc("更多")).click()
            val moreSlider = device.wait(Until.findObject(By.desc("周数调节")), 5000)
            assertEquals("android.widget.SeekBar", moreSlider.className)
            SystemClock.sleep(350)
            val moreBounds = moreSlider.visibleBounds
            val pixels = capture("10-continuous-week-more")
            val x = moreBounds.left + context.dp(25) + (moreBounds.width() - context.dp(50)) / 4
            val blue = pixels.getPixel(x, moreBounds.centerY())
            assertTrue(
                "Selected rail must be bright blue",
                Color.blue(blue) > 180 && Color.red(blue) < 50,
            )
            pixels.recycle()
            device.click(moreBounds.right - context.dp(25), moreBounds.centerY())
            scenario.onActivity { assertEquals(it.data.table.maxWeek, it.selectedWeek) }
            device.pressBack()
            assertTrue(device.wait(Until.gone(By.desc("周数调节")), 3000))

            scenario.onActivity {
                it.selectedWeek = 11
                it.render()
            }
            device.findObject(By.desc("选择周数")).click()
            val picker = device.wait(Until.findObject(By.desc("周数调节")), 5000)
            SystemClock.sleep(350)
            capture("11-continuous-week-picker").recycle()
            val pickerBounds = picker.visibleBounds
            device.click(pickerBounds.left + context.dp(25), pickerBounds.centerY())
            assertTrue(device.wait(Until.gone(By.desc("周数调节")), 3000))
            scenario.onActivity { assertEquals(1, it.selectedWeek) }

            device.findObject(By.desc("选择周数")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("周数调节")), 5000))
            fun seekNode(
                node: android.view.accessibility.AccessibilityNodeInfo?
            ): android.view.accessibility.AccessibilityNodeInfo? {
                if (node == null || node.contentDescription == "周数调节") return node
                for (i in 0 until node.childCount) seekNode(node.getChild(i))?.let {
                    return it
                }
                return null
            }
            val accessible = seekNode(instrumentation.uiAutomation.rootInActiveWindow)!!
            assertEquals(1f, accessible.rangeInfo.min, 0f)
            assertEquals(20f, accessible.rangeInfo.max, 0f)
            assertTrue(
                accessible.performAction(
                    android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
                        .ACTION_SET_PROGRESS
                        .id,
                    android.os.Bundle().apply {
                        putFloat(
                            android.view.accessibility.AccessibilityNodeInfo
                                .ACTION_ARGUMENT_PROGRESS_VALUE,
                            11f,
                        )
                    },
                )
            )
            assertTrue(device.wait(Until.hasObject(By.text("第 11 周")), 3000))
            device.pressBack()
            assertTrue(device.wait(Until.gone(By.desc("周数调节")), 3000))
            scenario.onActivity { assertEquals(11, it.selectedWeek) }
        }
    }

    @Test
    fun productInformationAndImportHelpHaveNoOriginalBrandLinks() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            device.findObject(By.desc("更多")).click()
            assertTrue(device.wait(Until.hasObject(By.text("关于")), 5000))
            assertNull(device.findObject(By.text("联系我们")))
            device.findObject(By.text("关于")).click()
            assertTrue(device.wait(Until.hasObject(By.text("iTimeTable")), 5000))
            assertNull(device.findObject(By.text("原版分析基线")))
            assertNull(device.findObject(By.textContains("itimetable")))
            capture("12-itimetable-about").recycle()
            device.pressBack()
            device.findObject(By.desc("导入课表")).click()
            assertTrue(device.wait(Until.hasObject(By.text("从备份文件导入")), 5000))
            device.findObject(By.text("从备份文件导入")).click()
            assertTrue(device.wait(Until.hasObject(By.text("选择备份文件")), 5000))
            assertNull(device.findObject(By.textContains("itimetable")))
            device.pressBack()
            scenario.onActivity {
                it.importMode = "backup"
                it.navigate("fileImport")
            }
            assertTrue(device.wait(Until.hasObject(By.text("选择备份文件")), 5000))
            assertNull(device.findObject(By.textContains("itimetable")))
            scenario.onActivity {
                it.importMode = "csv"
                it.render()
            }
            val guideSelector = By.res(context.packageName, "tv_guide")
            val guide =
                device.findObject(guideSelector)
                    ?: device
                        .findObject(By.clazz("android.widget.ScrollView"))
                        .scrollUntil(Direction.DOWN, Until.findObject(guideSelector))
            assertNotNull("CSV help must be reachable by scrolling", guide)
            device.waitForIdle(3000)
            device.findObject(guideSelector).click()
            // A tap during the tail of ScrollView deceleration stops scrolling first.
            if (!device.wait(Until.hasObject(By.text("CSV 导入教程")), 800))
                device.findObject(guideSelector).click()
            val csvHelpOpen = device.wait(Until.hasObject(By.text("CSV 导入教程")), 5000)
            capture("13-csv-help").recycle()
            assertTrue("CSV help must open locally", csvHelpOpen)
            assertNull(device.findObject(By.clazz("android.webkit.WebView")))
            device.pressBack()
            scenario.onActivity {
                it.importMode = "html"
                it.render()
            }
            device.wait(Until.findObject(By.res(context.packageName, "tv_way")), 5000).click()
            assertTrue(device.wait(Until.hasObject(By.text("HTML 导入教程")), 5000))
            assertNull(device.findObject(By.clazz("android.webkit.WebView")))
            device.pressBack()
        }
    }

    @Test
    fun floatingTabsNavigateDragAndRestore() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            capture("01-light-schedule").recycle()
            device.findObject(By.desc("导入课表")).click()
            assertTrue(device.wait(Until.hasObject(By.text("选择学校")), 5000))
            device.findObject(By.desc("全局设置导航")).click()
            assertTrue(device.wait(Until.hasObject(By.text("课表外观")), 5000))
            device.findObject(By.text("课表外观")).click()
            assertTrue(device.wait(Until.hasObject(By.text("使用纯色背景")), 5000))
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.text("使用纯色背景")), 8000))
            device.findObject(By.desc("返回")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("日程导航")), 5000))
            val start = device.findObject(By.desc("课表导航")).visibleCenter
            val end = device.findObject(By.desc("全局设置导航")).visibleCenter
            assertTrue(device.swipe(start.x, start.y, end.x, end.y, 20))
            assertTrue(device.wait(Until.hasObject(By.text("显示主题")), 5000))
            device.findObject(By.desc("课表导航")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("选择周数")), 5000))
            device.findObject(By.desc("分享课表")).click()
            assertTrue(device.wait(Until.hasObject(By.text("导出为备份")), 5000))
            capture("02-glass-menu").recycle()
            device.pressBack()
            device.findObject(By.desc("更多")).click()
            assertTrue(device.wait(Until.hasObject(By.text("课表设置")), 5000))
            assertNull(device.findObject(By.text("苏大生活")))
            capture("03-glass-sheet").recycle()
            device.pressBack()
        }
    }

    @Test
    fun reducedMotionAndTransparencyPersistWithLegacyEscape() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            device.findObject(By.desc("全局设置导航")).click()
            assertTrue(device.wait(Until.hasObject(By.text("液态玻璃与动态效果")), 5000))
            device.findObject(By.text("液态玻璃与动态效果")).click()
            assertTrue(device.wait(Until.hasObject(By.text("减少透明度")), 5000))
            device.findObject(By.text("减少透明度")).click()
            SystemClock.sleep(450)
            device.findObject(By.text("减少动态效果")).click()
            SystemClock.sleep(450)
            scenario.recreate()
            assertTrue(device.wait(Until.hasObject(By.text("减少动态效果")), 8000))
            scenario.onActivity {
                assertTrue(it.glassScene.reducedMotion)
                assertTrue(it.glassScene.reducedTransparency)
            }
            runBlocking {
                assertEquals("true", repo.settings()["reduceMotion"])
                assertEquals("true", repo.settings()["reduceTransparency"])
            }
            capture("04-reduced-transparency").recycle()
            device.findObject(By.text("液态玻璃界面")).click()
            SystemClock.sleep(450)
            scenario.onActivity {
                assertFalse(it.glassScene.effectsEnabled)
                it.screen = "schedule"
                it.render()
            }
            assertTrue(device.wait(Until.hasObject(By.desc("添加课程")), 5000))
            assertNull(device.findObject(By.desc("课表导航")))
        }
    }

    @Test
    fun backgroundChangesAdaptInkAndSoftwareCanvasRemainsUsable() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            scenario.onActivity {
                it.root.removeAllViews()
                it.root.setBackgroundColor(Color.BLACK)
                it.glassScene.invalidate()
            }
            SystemClock.sleep(350)
            scenario.onActivity { it.glassScene.invalidate() }
            SystemClock.sleep(200)
            scenario.onActivity {
                assertTrue("Glass must adapt to a dark backdrop", it.glassScene.tabs!!.isDark)
                assertFalse(
                    "Status icons must stay readable on a dark backdrop",
                    androidx.core.view.WindowCompat.getInsetsController(it.window, it.root)
                        .isAppearanceLightStatusBars,
                )
            }
            capture("05-dark-backdrop").recycle()
            scenario.onActivity {
                it.root.setBackgroundColor(Color.WHITE)
                it.glassScene.invalidate()
            }
            SystemClock.sleep(350)
            scenario.onActivity { it.glassScene.invalidate() }
            SystemClock.sleep(200)
            scenario.onActivity {
                assertFalse("Glass must adapt to a bright backdrop", it.glassScene.tabs!!.isDark)
                assertTrue(
                    "Status icons must stay readable on a bright backdrop",
                    androidx.core.view.WindowCompat.getInsetsController(it.window, it.root)
                        .isAppearanceLightStatusBars,
                )
                it.glassScene.tabs!!.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            }
            capture("06-software-fallback").recycle()
            assertTrue(device.findObject(By.desc("导入课表")).isEnabled)
        }
    }

    @Test
    fun actualGpuRefractionChangesBackdropPixels() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitHome()
            val navBounds = Rect()
            scenario.onActivity { activity ->
                assertEquals("agsl-refraction", activity.glassScene.rendererName)
                activity.root.removeAllViews()
                activity.root.background =
                    object : Drawable() {
                        private val paint = Paint()

                        override fun draw(canvas: Canvas) {
                            canvas.drawColor(Color.rgb(226, 237, 247))
                            paint.color = Color.rgb(71, 101, 165)
                            var x = 0f
                            while (x < bounds.width()) {
                                canvas.drawRect(x, 0f, x + 12, bounds.height().toFloat(), paint)
                                x += 30
                            }
                        }

                        override fun setAlpha(alpha: Int) {}

                        override fun setColorFilter(filter: ColorFilter?) {}

                        @Deprecated("Drawable compatibility")
                        override fun getOpacity() = PixelFormat.OPAQUE
                    }
                val nav = activity.glassScene.tabs!!
                nav.getGlobalVisibleRect(navBounds)
                nav.refractionStrength = 0f
                activity.glassScene.invalidate()
            }
            SystemClock.sleep(400)
            val flat = capture("07-optics-disabled")
            scenario.onActivity {
                it.glassScene.tabs!!.refractionStrength = 1f
                it.glassScene.invalidate()
            }
            SystemClock.sleep(400)
            val refracted = capture("08-optics-enabled")
            var changed = 0
            for (y in navBounds.top + 4 until navBounds.bottom - 4 step 2) {
                for (x in navBounds.left + 12 until navBounds.right - 12 step 2) {
                    val a = flat.getPixel(x, y)
                    val b = refracted.getPixel(x, y)
                    if (
                        abs(Color.red(a) - Color.red(b)) +
                            abs(Color.green(a) - Color.green(b)) +
                            abs(Color.blue(a) - Color.blue(b)) > 12
                    )
                        changed++
                }
            }
            flat.recycle()
            refracted.recycle()
            assertTrue(
                "Real background pixels must move under the lens (changed=$changed)",
                changed > 300,
            )
            File(context.getExternalFilesDir(null), "glass-acceptance/optics.json")
                .writeText("{\"changed_sample_pixels\":$changed,\"threshold\":300}")
        }
    }
}
