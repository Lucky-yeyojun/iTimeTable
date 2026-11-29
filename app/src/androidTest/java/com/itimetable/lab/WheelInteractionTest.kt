package com.itimetable.lab

import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.domain.Meeting
import com.itimetable.lab.ui.*
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class WheelInteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo get() = (context.applicationContext as LabApplication).repository
    private var previous = emptyMap<String, String>()
    private var idleTimeout = 0L
    private var activeFinger: Finger? = null
    private val evidence get() = File(context.getExternalFilesDir(null), "wheels-1.3.2").apply { mkdirs() }

    @Before fun setup() = runBlocking {
        idleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
    }

    @After fun cleanup() = runBlocking {
        activeFinger?.cancel()
        Configurator.getInstance().waitForIdleTimeout = idleTimeout
        for (key in listOf("liquidGlass", "reduceMotion")) {
            previous[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
    }

    private fun home(scenario: ActivityScenario<MainActivity>) {
        assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 10000))
        scenario.onActivity { it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    private fun nodes(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { nodes(view.getChildAt(it)) } else emptyList()

    private fun wheel(label: String): IosWheel = WindowInspector.getGlobalWindowViews()
        .flatMap { nodes(it) }.filterIsInstance<IosWheel>().last { it.isShown && it.label == label }

    private fun container(): FrameLayout = WindowInspector.getGlobalWindowViews().flatMap { nodes(it) }
        .filterIsInstance<FrameLayout>().last { it.isShown && it.id == com.google.android.material.R.id.design_bottom_sheet }

    private class CountingWheel(owner: MainActivity, gate: WheelSheetTouchGate, initial: Int) :
        IosWheel(owner, "测试滚轮", 0, 59, initial, gate, { "%02d".format(it) }) {
        val pulses = mutableListOf<Long>()
        val touches = mutableListOf<Int>()
        override fun onTouchEvent(event: MotionEvent): Boolean {
            touches.add(event.actionMasked)
            return super.onTouchEvent(event)
        }
        override fun performHapticFeedback(constant: Int): Boolean {
            pulses.add(SystemClock.uptimeMillis())
            return true
        }
    }

    private fun fixture(scenario: ActivityScenario<MainActivity>, initial: Int): Pair<BottomSheetDialog, CountingWheel> {
        lateinit var sheet: BottomSheetDialog
        lateinit var control: CountingWheel
        scenario.onActivity { owner ->
            val created = owner.iosSheet("滚轮验收", wheelContent = true)
            sheet = created.first
            control = CountingWheel(owner, WheelSheetTouchGate(sheet.behavior), initial)
            created.second.addView(control, LinearLayout.LayoutParams(-1, owner.dp(228)))
            sheet.present()
        }
        assertTrue(device.wait(Until.hasObject(By.desc("测试滚轮")), 5000))
        // Wait until the modal entrance finishes; it otherwise may consume the first touch.
        val deadline = SystemClock.uptimeMillis() + 2500
        var ready = false
        do {
            scenario.onActivity { ready = sheet.behavior.state == BottomSheetBehavior.STATE_EXPANDED && control.hasWindowFocus() }
            if (!ready) SystemClock.sleep(32)
        } while (!ready && SystemClock.uptimeMillis() < deadline)
        assertTrue("Wheel dialog must be expanded and focused", ready)
        SystemClock.sleep(350)
        return sheet to control
    }

    private inner class Finger(scenario: ActivityScenario<MainActivity>, view: IosWheel) {
        private val time = SystemClock.uptimeMillis()
        private var x = 0f
        private var center = 0f
        private var row = 0f
        private var last = 0f
        init {
            scenario.onActivity {
                val point = IntArray(2)
                view.getLocationOnScreen(point)
                x = point[0] + view.width / 2f
                center = point[1] + view.height / 2f
                row = it.dp(44).toFloat()
            }
            send(MotionEvent.ACTION_DOWN, 0f)
            activeFinger = this
        }
        fun send(action: Int, rows: Float) {
            last = rows
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, center - rows * row, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            val delivered = instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
            assertTrue("Touch event must reach the sheet", delivered)
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) activeFinger = null
        }
        fun cancel() { runCatching { send(MotionEvent.ACTION_CANCEL, last) }; activeFinger = null }
    }

    @Test fun fractionalDragStaysUnderFingerAndDoesNotRepeatHapticsAtRest() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            val (sheet, control) = fixture(scenario, 10)
            val finger = Finger(scenario, control)
            try {
                scenario.onActivity { assertFalse("Wheel DOWN must lock the sheet: ${control.touches}", sheet.behavior.isDraggable) }
                finger.send(MotionEvent.ACTION_MOVE, .35f)
                SystemClock.sleep(200)
                scenario.onActivity {
                    assertEquals("slop=${ViewConfiguration.get(context).scaledTouchSlop}, touches=${control.touches}", 10.35f, control.visualValue, .02f)
                    assertEquals(0, control.pulses.size)
                    assertFalse(sheet.behavior.isDraggable)
                }
                finger.send(MotionEvent.ACTION_MOVE, .75f)
                SystemClock.sleep(200)
                for (delta in listOf(.74f, .76f, .75f)) {
                    finger.send(MotionEvent.ACTION_MOVE, delta)
                    SystemClock.sleep(32)
                }
                scenario.onActivity {
                    assertEquals(10.75f, control.visualValue, .02f)
                    assertEquals("Only the single crossed value should tick", 1, control.pulses.size)
                }
            } finally { finger.cancel() }
            SystemClock.sleep(250)
            scenario.onActivity {
                assertEquals(11f, control.visualValue, .001f)
                assertEquals(1, control.pulses.size)
                assertFalse("Guarded panels remain protected after wheel gestures", sheet.behavior.isDraggable)
                sheet.dismiss()
            }
        }
    }

    @Test fun linkedPeriodWheelsKeepSheetStationaryAndRespectEndMinimum() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            val meeting = Meeting(day = 3, startNode = 5, step = 2)
            var saved = false
            scenario.onActivity { it.chooseNodes(meeting) { saved = true } }
            assertTrue(device.wait(Until.hasObject(By.desc("开始节次")), 5000))
            SystemClock.sleep(250)
            lateinit var start: IosWheel
            var originalY = 0
            scenario.onActivity {
                start = wheel("开始节次")
                originalY = container().top
            }
            val finger = Finger(scenario, start)
            try {
                for (rows in listOf(-1.75f, -1.5f, .5f, 2.2f)) {
                    finger.send(MotionEvent.ACTION_MOVE, rows)
                    SystemClock.sleep(80)
                    scenario.onActivity {
                        assertEquals(5f + rows, start.visualValue, .03f)
                        assertEquals("BottomSheet must not move with the wheel", originalY, container().top)
                        assertFalse(BottomSheetBehavior.from(container()).isDraggable)
                        assertTrue(wheel("结束节次").value >= start.value)
                    }
                }
            } finally { finger.cancel() }
            SystemClock.sleep(250)
            assertTrue(device.takeScreenshot(File(evidence, "01-period-wheels.png")))
            device.findObjects(By.text("保存")).last().click()
            scenario.onActivity {
                assertTrue(saved)
                assertEquals(7, meeting.startNode)
                assertTrue(meeting.step >= 1)
                assertEquals(3, meeting.day)
            }
        }
    }

    @Test fun flingSettlesOnceAndNewTouchStopsItWithoutFeedbackStorm() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            val (sheet, control) = fixture(scenario, 20)
            val finger = Finger(scenario, control)
            for (rows in listOf(.6f, 1.2f, 1.8f)) {
                finger.send(MotionEvent.ACTION_MOVE, rows)
                SystemClock.sleep(20)
            }
            finger.send(MotionEvent.ACTION_UP, 1.8f)
            var last = 21.8f
            var settlingBack = false
            val samples = mutableListOf<Float>()
            repeat(5) {
                SystemClock.sleep(32)
                scenario.onActivity {
                    val current = control.visualValue
                    samples.add(current)
                    // Nearest-row settling may move back by at most half a row, once.
                    if (current < last - .01f) {
                        assertTrue("Unexpected reversal: $last -> $current; $samples", last - current <= .51f)
                        settlingBack = true
                    } else if (settlingBack) {
                        assertTrue("Wheel oscillated after settling: $samples", current <= last + .01f)
                    }
                    last = current
                }
            }
            val grab = Finger(scenario, control)
            var frozen = 0f
            scenario.onActivity { frozen = control.visualValue }
            SystemClock.sleep(150)
            scenario.onActivity { assertEquals(frozen, control.visualValue, .001f) }
            grab.cancel()
            SystemClock.sleep(300)
            var count = 0
            scenario.onActivity {
                count = control.pulses.size
                assertTrue(control.pulses.zipWithNext().all { (a, b) -> b - a >= 60 })
                assertEquals(control.value.toFloat(), control.visualValue, .001f)
            }
            SystemClock.sleep(300)
            scenario.onActivity { assertEquals(count, control.pulses.size); sheet.dismiss() }
        }
    }

    @Test fun timePickerHasHourMinuteWheelsAndOnlyCommitsOnSave() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            var selected = "unchanged"
            scenario.onActivity { it.pickTime("11:10") { result -> selected = result } }
            assertTrue(device.wait(Until.hasObject(By.desc("小时")), 5000))
            scenario.onActivity {
                assertEquals(11, wheel("小时").value)
                assertEquals(10, wheel("分钟").value)
                wheel("小时").setValue(9)
                wheel("分钟").setValue(5)
                assertEquals("unchanged", selected)
            }
            SystemClock.sleep(150)
            assertTrue(device.takeScreenshot(File(evidence, "02-time-wheels.png")))
            device.findObjects(By.text("保存")).last().click()
            scenario.onActivity { assertEquals("09:05", selected) }
            scenario.onActivity { it.pickTime("23:59") { result -> selected = result } }
            assertTrue(device.wait(Until.hasObject(By.desc("分钟")), 5000))
            scenario.onActivity {
                assertEquals(23, wheel("小时").value)
                assertEquals(59, wheel("分钟").value)
                wheel("小时").setValue(0)
            }
            device.findObject(By.desc("关闭选择时间")).click()
            assertNotNull(device.wait(Until.findObject(By.text("放弃本次编辑？")),3000))
            device.findObject(By.text("放弃并关闭")).click()
            scenario.onActivity { assertEquals("09:05", selected) }
            scenario.onActivity {it.pickTime("09:05") {result->selected=result}}
            assertNotNull(device.wait(Until.findObject(By.desc("关闭选择时间")),3000))
            device.findObject(By.desc("关闭选择时间")).click()
            assertTrue(device.wait(Until.gone(By.desc("小时")),3000))
            assertNull(device.findObject(By.text("放弃本次编辑？")))
        }
    }
}
