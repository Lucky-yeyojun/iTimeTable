package com.itimetable.lab

import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.itimetable.lab.ui.MainActivity
import com.itimetable.lab.ui.openGlassTab
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises real pointer input and accessibility output without changing course data. */
@RunWith(AndroidJUnit4::class)
class NavigationInteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo get() = (context.applicationContext as LabApplication).repository
    private val descriptions = listOf("课表导航", "导入课表", "日程导航", "全局设置导航")
    private var previous = emptyMap<String, String>()
    private var idleTimeout = 0L
    private var activeFinger: Finger? = null
    private val evidence get() = File(context.getExternalFilesDir(null), "navigation-1.3.1").apply { mkdirs() }

    @Before fun setup() = runBlocking {
        idleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
    }

    @After fun restore() = runBlocking {
        activeFinger?.cancel()
        Configurator.getInstance().waitForIdleTimeout = idleTimeout
        for (key in listOf("liquidGlass", "reduceMotion")) {
            previous[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
    }

    private fun home(scenario: ActivityScenario<MainActivity>): Rect {
        assertTrue(device.wait(Until.hasObject(By.desc(descriptions[0])), 10000))
        scenario.onActivity {
            it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            it.openGlassTab("schedule")
            it.glassScene.tabs!!.select(0, animate = false)
        }
        assertTrue(device.wait(Until.hasObject(By.desc(descriptions[0])), 10000))
        SystemClock.sleep(200)
        val bounds = Rect()
        scenario.onActivity {
            val bar = it.glassScene.tabs!!
            val location = IntArray(2)
            bar.getLocationOnScreen(location)
            bounds.set(location[0], location[1], location[0] + bar.width, location[1] + bar.height)
        }
        return bounds
    }

    private fun position(scenario: ActivityScenario<MainActivity>): Float {
        var result = Float.NaN
        scenario.onActivity { result = it.glassScene.tabs!!.visualPosition }
        return result
    }

    private inner class Finger(private val bounds: Rect, start: Float, grip: Float = 0f) {
        private val downTime = SystemClock.uptimeMillis()
        private val cell = bounds.width() / 4f
        private val gripOffset = grip
        private var lastValue = start
        init { send(MotionEvent.ACTION_DOWN, start); activeFinger = this }
        fun cancel() {
            runCatching { send(MotionEvent.ACTION_CANCEL, lastValue) }
            activeFinger = null
        }
        fun send(action: Int, value: Float) {
            lastValue = value
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                bounds.left + (value + .5f + gripOffset) * cell, bounds.exactCenterY(), 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
            event.recycle()
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) activeFinger = null
        }
    }

    private fun assertRenderedSelection(index: Int) {
        // Compose exposes the description as a child. Refresh the real Tab node rather than
        // searching the cached tree for a selected flag during an ongoing touch gesture.
        val deadline = SystemClock.uptimeMillis() + 2000
        var selected = false
        do {
            selected = device.findObject(By.desc(descriptions[index])).parent.isSelected
            if (!selected) SystemClock.sleep(32)
        } while (!selected && SystemClock.uptimeMillis() < deadline)
        if (!selected) {
            device.dumpWindowHierarchy(File(evidence, "selection-failure-$index.xml"))
            device.takeScreenshot(File(evidence, "selection-failure-$index.png"))
        }
        assertTrue("Actual capsule's tab must be selected: $index", selected)
        for (other in descriptions.indices.filter { it != index }) {
            assertFalse("Other tab highlighted early: $other", device.findObject(By.desc(descriptions[other])).parent.isSelected)
        }
    }

    @Test fun holdingTabDoesNotShowPressRectangleOrScaleDock() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val bounds = home(scenario)
            val before = instrumentation.uiAutomation.takeScreenshot()!!
            val finger = Finger(bounds, 3f)
            try {
                SystemClock.sleep(160)
                val held = instrumentation.uiAutomation.takeScreenshot()!!
                File(evidence, "01-held-no-overlay.png").outputStream().use {
                    assertTrue(held.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
                }
                // Interior corner of the unselected final tab: away from icon, lens and rim.
                val cx = bounds.left + bounds.width() * 3 / 4 + bounds.height() / 5
                val cy = bounds.top + bounds.height() / 4
                var difference = 0
                for (x in cx - 3..cx + 3) for (y in cy - 3..cy + 3) {
                    val a = before.getPixel(x, y)
                    val b = held.getPixel(x, y)
                    difference += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
                }
                assertTrue("Press darkened an unselected tab: $difference", difference / (49f * 3) < 8f)
                scenario.onActivity {
                    assertEquals(1f, it.glassScene.tabs!!.scaleX, .0001f)
                    assertEquals(1f, it.glassScene.tabs!!.scaleY, .0001f)
                }
                assertEquals(0f, position(scenario), .001f)
                assertRenderedSelection(0)
                held.recycle()
            } finally { finger.send(MotionEvent.ACTION_CANCEL, 3f); before.recycle() }
        }
    }

    @Test fun dragFollowsFingerAtEverySampleAndHighlightFollowsCapsule() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val bounds = home(scenario)
            // Grab off center: the lens must not jump to center itself under the finger.
            val finger = Finger(bounds, 0f, grip = .12f)
            val trace = StringBuilder("requested,actual,errorPixels\n")
            try {
                for (target in listOf(.2f, .65f, 1.35f, 2.05f, 1f, .25f, 2.8f)) {
                    finger.send(MotionEvent.ACTION_MOVE, target)
                    SystemClock.sleep(32)
                    val actual = position(scenario)
                    val error = abs(target - actual) * bounds.width() / 4
                    trace.append("$target,$actual,$error\n")
                    assertTrue("Drag lag or lost movement: target=$target actual=$actual error=$error px", error < 2f)
                    assertRenderedSelection(target.roundToInt())
                }
                assertTrue(device.takeScreenshot(File(evidence, "02-drag-highlight.png")))
            } finally {
                finger.send(MotionEvent.ACTION_UP, 2.8f)
                File(evidence, "motion.csv").writeText(trace.toString())
            }
            SystemClock.sleep(650)
            assertEquals(3f, position(scenario), .01f)
            assertRenderedSelection(3)
            scenario.onActivity { assertEquals("settings", it.screen) }
            assertTrue(device.takeScreenshot(File(evidence, "03-snapped-settings.png")))
            assertNotNull(device.findObject(By.desc("添加课程")))
        }
    }

    @Test fun releaseOverOriginalAndCancelBothRestoreCorrectTab() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val bounds = home(scenario)
            val shortDrag = Finger(bounds, 0f)
            shortDrag.send(MotionEvent.ACTION_MOVE, .35f)
            SystemClock.sleep(32)
            assertEquals(.35f, position(scenario), .01f)
            shortDrag.send(MotionEvent.ACTION_UP, .35f)
            SystemClock.sleep(650)
            assertEquals(0f, position(scenario), .01f)
            val canceled = Finger(bounds, 0f)
            canceled.send(MotionEvent.ACTION_MOVE, 1.3f)
            SystemClock.sleep(32)
            assertEquals(1.3f, position(scenario), .01f)
            canceled.send(MotionEvent.ACTION_CANCEL, 1.3f)
            SystemClock.sleep(650)
            assertEquals(0f, position(scenario), .01f)
            assertRenderedSelection(0)
            scenario.onActivity { assertEquals("schedule", it.screen) }
        }
    }

    @Test fun fingerCanInterruptTapSpringWithoutIconsJumpingToDestination() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val bounds = home(scenario)
            val tap = Finger(bounds, 3f)
            tap.send(MotionEvent.ACTION_UP, 3f)
            SystemClock.sleep(32)
            val caught = position(scenario)
            assertTrue("Tap should spring, not teleport: $caught", caught in 0f..2.8f)
            val finger = Finger(bounds, caught)
            val grabbed = position(scenario)
            SystemClock.sleep(100)
            val frozen = position(scenario)
            assertEquals("Press must freeze the in-flight lens", grabbed, frozen, .001f)
            assertRenderedSelection(frozen.roundToInt().coerceIn(0, 3))
            val target = (frozen - .65f).coerceAtLeast(0f)
            finger.send(MotionEvent.ACTION_MOVE, caught - .65f)
            SystemClock.sleep(32)
            assertEquals(target, position(scenario), .01f)
            finger.send(MotionEvent.ACTION_UP, caught - .65f)
            SystemClock.sleep(650)
            assertEquals(target.roundToInt().toFloat(), position(scenario), .01f)
            assertRenderedSelection(target.roundToInt())
        }
    }

    @Test fun reducedMotionKeepsDirectDragAndInstantRelease() {
        runBlocking { repo.setting("reduceMotion", "true") }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val bounds = home(scenario)
            val finger = Finger(bounds, 0f)
            finger.send(MotionEvent.ACTION_MOVE, 1.2f)
            SystemClock.sleep(32)
            assertEquals(1.2f, position(scenario), .01f)
            assertRenderedSelection(1)
            finger.send(MotionEvent.ACTION_UP, 1.2f)
            SystemClock.sleep(100)
            assertEquals(1f, position(scenario), .001f)
        }
    }

    @Test fun tapHasOneFeedbackAndDragOnlyTicksOnActualCrossings() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            val effects = mutableListOf<Int>()
            scenario.onActivity { activity ->
                val old = activity.glassScene.tabs!!
                val params = old.layoutParams
                activity.glassScene.dock.removeView(old)
                val dock = object : com.itimetable.lab.ui.GlassTabBar(activity) {
                    override fun performHapticFeedback(constant: Int): Boolean {
                        effects.add(constant)
                        return true
                    }
                }
                activity.glassScene.tabs = dock
                activity.glassScene.dock.addView(dock, 0, params)
            }
            val bounds = home(scenario)
            val tap = Finger(bounds, 3f)
            tap.send(MotionEvent.ACTION_UP, 3f)
            SystemClock.sleep(650)
            scenario.onActivity {
                assertEquals(listOf(android.view.HapticFeedbackConstants.CONTEXT_CLICK), effects)
            }
            val drag = Finger(bounds, 3f)
            for (value in listOf(2.3f, 1.3f, .3f)) {
                drag.send(MotionEvent.ACTION_MOVE, value)
                SystemClock.sleep(100)
            }
            var count = 0
            scenario.onActivity { count = effects.size }
            for (value in listOf(.31f, .29f, .32f)) {
                drag.send(MotionEvent.ACTION_MOVE, value)
                SystemClock.sleep(32)
            }
            drag.send(MotionEvent.ACTION_UP, .32f)
            SystemClock.sleep(650)
            scenario.onActivity {
                assertEquals("One tap and three crossed tabs", 4, effects.size)
                assertEquals("No extra vibration while holding or settling", count, effects.size)
            }
        }
    }
}
