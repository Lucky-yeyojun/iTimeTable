package com.itimetable.lab

import android.appwidget.*
import android.content.*
import android.graphics.Bitmap
import android.os.*
import android.view.*
import android.widget.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class MotionDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val date = Rules.monday(LocalDate.now().plusYears(3))
    private val keys =
        listOf(
            "currentTable",
            "theme",
            "liquidGlass",
            "reduceMotion",
            AgendaCompletionRules.RETENTION_KEY,
        )

    private data class Saved(
        val prefs: Map<String, String>,
        val events: MutableList<Long> = mutableListOf(),
        var table: Long = 0,
    )

    private lateinit var saved: Saved
    private var oldIdle = 0L
    private val checkpoint
        get() = File(context.cacheDir, "motion-checkpoint.json")

    private val folder
        get() = File(context.getExternalFilesDir(null), "motion-acceptance").apply { mkdirs() }

    private fun persist() {
        checkpoint.writeText(repo.gson.toJson(saved))
    }

    private suspend fun restore(s: Saved) {
        s.events.forEach {
            if (repo.dao.agendaEvent(it)?.details?.note == "motion-owned")
                repo.dao.deleteAgendaEvent(it)
        }
        if (repo.dao.table(s.table)?.name == "体验示例") {
            repo.dao.deleteTable(s.table)
            repo.removeSetting("appearanceBefore140.${s.table}")
        }
        keys.forEach { k -> s.prefs[k]?.let { repo.setting(k, it) } ?: repo.removeSetting(k) }
    }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists())
            restore(repo.gson.fromJson(checkpoint.readText(), Saved::class.java))
        saved = Saved(repo.settings().filterKeys { it in keys })
        persist()
        oldIdle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
        saved.table = repo.dao.insert(Table(name = "体验示例", startDate = date.toString(), nodes = 20))
        persist()
        repo.setting("currentTable", saved.table.toString())
        repo.setting("theme", "浅色")
        repo.setting("liquidGlass", "true")
        repo.setting("reduceMotion", "false")
        repo.setting(AgendaCompletionRules.RETENTION_KEY, "0")
        for ((day, start, end, title) in
            listOf(
                listOf("0", "08:00", "10:00", "晨间阅读"),
                listOf("0", "09:00", "11:00", "项目讨论"),
                listOf("1", "14:00", "16:00", "图书馆自习"),
                listOf("2", "18:00", "19:00", "运动"),
                listOf("4", "20:00", "22:00", "社团活动"),
                listOf("6", "09:00", "11:00", "周末计划"),
            )) {
            val d = date.plusDays(day.toLong())
            saved.events +=
                repo.saveAgenda(
                    AgendaDraft(
                        title = title,
                        note = "motion-owned",
                        startDate = "$d",
                        endDate = "$d",
                        startTime = start,
                        endTime = end,
                    )
                )
            persist()
        }
        saved.events +=
            repo.saveAgenda(
                AgendaDraft(
                    title = "每日整理",
                    note = "motion-owned",
                    startDate = "$date",
                    endDate = "$date",
                    startTime = "12:00",
                    endTime = "13:00",
                    repeat = "DAILY",
                )
            )
        persist()
        saved.events +=
            repo.saveAgenda(
                AgendaDraft(
                    title = "全天计划",
                    note = "motion-owned",
                    startDate = "$date",
                    endDate = "$date",
                    allDay = true,
                )
            )
        persist()
    }

    @After
    fun cleanup() = runBlocking {
        restore(saved)
        checkpoint.delete()
        SystemRefresh.update(context)
        Configurator.getInstance().waitForIdleTimeout = oldIdle
    }

    private fun all(v: View): List<View> =
        listOf(v) +
            (if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else emptyList())

    private fun await(label: String, check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 12000
        while (!check() && SystemClock.uptimeMillis() < until) SystemClock.sleep(70)
        assertTrue(label, check())
    }

    private fun launch(
        beforeClose: () -> Unit = {},
        block: (ActivityScenario<MainActivity>) -> Unit,
    ) {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            await("App loaded") {
                var ok = false
                s.onActivity { ok = it.data.table.id == saved.table }
                ok
            }
            try {
                block(s)
            } finally {
                beforeClose()
                inst.runOnMainSync {
                    val registry =
                        androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
                            .getInstance()
                    androidx.test.runner.lifecycle.Stage.values()
                        .filter { it != androidx.test.runner.lifecycle.Stage.DESTROYED }
                        .flatMap { registry.getActivitiesInStage(it) }
                        .filterIsInstance<MainActivity>()
                        .distinct()
                        .forEach { it.finish() }
                }
            }
        }
    }

    private fun shot(name: String) {
        SystemClock.sleep(250)
        device.takeScreenshot(File(folder, "$name.png"))
    }

    // A widget PendingIntent can change tasks. Track the actual host instance rather than
    // ActivityScenario's task-bound lifecycle record, and still assert real destruction.
    private inner class WidgetHostActivity(val activity: MainActivity) {
        fun onActivity(action: (MainActivity) -> Unit) = inst.runOnMainSync { action(activity) }
    }

    private fun launchWidgetHost(host: AppWidgetHost, block: (WidgetHostActivity) -> Unit) {
        val activity =
            inst.startActivitySync(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as MainActivity
        val handle = WidgetHostActivity(activity)
        try {
            await("Widget host loaded") {
                var ready = false
                handle.onActivity {
                    ready = runCatching { it.data.table.id == saved.table }.getOrDefault(false)
                }
                ready
            }
            block(handle)
        } finally {
            host.stopListening()
            inst.runOnMainSync {
                val registry =
                    androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                val activities =
                    androidx.test.runner.lifecycle.Stage.values()
                        .filter { it != androidx.test.runner.lifecycle.Stage.DESTROYED }
                        .flatMap { registry.getActivitiesInStage(it) }
                        .filterIsInstance<MainActivity>() + activity
                activities.distinct().forEach { it.finish() }
            }
            await("Native widget host destroyed") { activity.isDestroyed }
        }
    }

    @Test
    fun settingsTitleCollapsesAndFlingCanBeInterrupted() = launch { s ->
        s.onActivity { it.navigate("settings") }
        inst.waitForIdleSync()
        SystemClock.sleep(400)
        shot("settings-top")
        var scroll: InsetScrollView? = null
        val frames = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val positions = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val sampled = java.util.concurrent.CountDownLatch(1)
        var beforeTouch = emptyList<Int>()
        var stopped = -1
        var afterTouch = -1
        s.onActivity { a ->
            scroll = a.root.findViewWithTag("page_scroll")
            assertEquals(
                !BuildConfig.CLASSIC_SCROLL,
                a.root.findViewWithTag<View>("page_large_title") != null,
            )
            a.window.addOnFrameMetricsAvailableListener(
                { _, metrics, _ -> frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION)) },
                Handler(Looper.getMainLooper()),
            )
            scroll!!.scrollTo(0, 0)
            scroll!!.viewTreeObserver.addOnScrollChangedListener { positions.add(scroll!!.scrollY) }
            scroll!!.fling(3000)
            // Observe and interrupt on the UI queue: onActivity's idle wait can outlive a native
            // fling.
            scroll!!.postDelayed(
                {
                    beforeTouch = positions.toList()
                    val now = SystemClock.uptimeMillis()
                    val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 180f, 200f, 0)
                    scroll!!.dispatchTouchEvent(event)
                    event.recycle()
                    stopped = scroll!!.scrollY
                    scroll!!.postDelayed(
                        {
                            afterTouch = scroll!!.scrollY
                            val end = SystemClock.uptimeMillis()
                            val cancel =
                                MotionEvent.obtain(
                                    end,
                                    end,
                                    MotionEvent.ACTION_CANCEL,
                                    180f,
                                    200f,
                                    0,
                                )
                            scroll!!.dispatchTouchEvent(cancel)
                            cancel.recycle()
                            sampled.countDown()
                        },
                        160,
                    )
                },
                80,
            )
        }
        assertTrue(
            "Inertia and touch samples completed",
            sampled.await(5, java.util.concurrent.TimeUnit.SECONDS),
        )
        assertTrue("Several actual moving frames: $beforeTouch", beforeTouch.distinct().size >= 2)
        assertTrue(
            "Inertia advances continuously: $beforeTouch",
            beforeTouch.zipWithNext().all { (a, b) -> b >= a },
        )
        assertTrue("Fling moved content", stopped > 20)
        assertEquals("A new touch stops inertia", stopped, afterTouch)
        shot("settings-scrolled")
        val durations = frames.toList().sorted()
        assertTrue("Animated frames recorded", durations.isNotEmpty())
        File(folder, "scroll-frame-sample.json")
            .writeText(
                org.json
                    .JSONObject()
                    .put("samples", durations.size)
                    .put("inertiaPositions", org.json.JSONArray(beforeTouch))
                    .put("interruptedAt", stopped)
                    .put("afterTouch", afterTouch)
                    .put("p50Ms", durations[durations.size / 2] / 1e6)
                    .put(
                        "p95Ms",
                        durations[
                            (durations.size * .95).toInt().coerceAtMost(durations.lastIndex)] / 1e6,
                    )
                    .put("scope", "Existing MuMu only; no before/after or physical-device claim")
                    .toString()
            )
    }

    @Test
    fun elasticEdgeReturnsAndVerticalMotionDoesNotTriggerDeletion() = launch { s ->
        s.onActivity {
            it.agendaDate = date
            it.navigate("agenda")
        }
        inst.waitForIdleSync()
        var scroll: InsetScrollView? = null
        s.onActivity {
            scroll = it.root.findViewWithTag("page_scroll")
            scroll!!.scrollTo(0, 0)
        }
        val at = IntArray(2)
        s.onActivity { scroll!!.getLocationOnScreen(at) }
        device.swipe(540, 700, 540, 1150, 20)
        SystemClock.sleep(700)
        s.onActivity { assertEquals(0f, scroll!!.getChildAt(0).translationY, .5f) }
        assertNotNull(runBlocking { repo.dao.agendaEvent(saved.events.first()) })
        shot("agenda-pending")
    }

    @Test
    fun pendingRepeatedSwipeHidesOnlyTheSelectedOccurrence() = launch { s ->
        s.onActivity {
            it.agendaDate = date
            it.navigate("agenda")
        }
        inst.waitForIdleSync()
        val card =
            device.wait(Until.findObject(By.desc("其他 每日整理")), 5000)
                ?: device.findObject(By.text("每日整理"))
        assertNotNull(card)
        val rect = card.visibleBounds
        device.swipe(rect.right - 18, rect.centerY(), rect.left + 18, rect.centerY(), 18)
        val id = saved.events[saved.events.size - 2]
        await("Occurrence hidden") {
            runBlocking { repo.snapshot().completion(id, date)?.hidden == true }
        }
        assertNotNull(runBlocking { repo.dao.agendaEvent(id) })
        assertNull(runBlocking { repo.snapshot().completion(id, date.plusDays(1)) })
    }

    @Test
    fun systemPhotoPickerAndDocumentDestinationsUseTheRightEntryPoints() = launch { s ->
        val create = ExportDocument().createIntent(context, "课程.ics")
        assertEquals("text/calendar", create.type)
        assertNotNull(
            create.getParcelableExtra<android.net.Uri>(
                android.provider.DocumentsContract.EXTRA_INITIAL_URI
            )
        )
        val open = ImportDocument().createIntent(context, arrayOf("*/*"))
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, open.action)
        s.onActivity { a ->
            a.chooseBackground.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        await("External photo picker displayed") {
            device.currentPackageName != context.packageName
        }
        assertTrue(ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context))
        shot("system-photo-picker")
        device.pressBack()
        await("Returned to app") { device.currentPackageName == context.packageName }
    }

    @Test
    fun nativeWeeklyAgendaScrollsAndOpensTheChosenDay() {
        val host = AppWidgetHost(context, 203025)
        val manager = AppWidgetManager.getInstance(context)
        val id = host.allocateAppWidgetId()
        try {
            inst.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
            try {
                assertTrue(
                    manager.bindAppWidgetIdIfAllowed(
                        id,
                        ComponentName(context, AgendaWeekWidget::class.java),
                    )
                )
            } finally {
                inst.uiAutomation.dropShellPermissionIdentity()
            }
            runBlocking {
                repo.setting(
                    "widget.$id.weekOffset",
                    ChronoUnit.WEEKS.between(Rules.monday(LocalDate.now()), date).toString(),
                )
            }
            launchWidgetHost(host) { s ->
                s.onActivity { a ->
                    val view = host.createView(a, id, manager.getAppWidgetInfo(id))
                    a.setContentView(
                        FrameLayout(a).apply {
                            setBackgroundColor(0xffe9edf4.toInt())
                            addView(
                                view,
                                FrameLayout.LayoutParams(a.dp(340), a.dp(480), Gravity.CENTER),
                            )
                        }
                    )
                    host.startListening()
                    view.updateAppWidgetSize(Bundle(), 340, 480, 340, 480)
                }
                runBlocking { SystemRefresh.update(context) }
                await("Native weekly agenda rows loaded") {
                    var ok = false
                    s.onActivity { a ->
                        ok =
                            all(a.window.decorView).filterIsInstance<ListView>().any {
                                it.id == R.id.widget_list &&
                                    it.count >= 16 &&
                                    all(it).any { child ->
                                        child.id == R.id.agenda_week_day_0 && child.isShown
                                    }
                            }
                    }
                    ok
                }
                await("Visible widget rows rendered") {
                    var ready = false
                    s.onActivity { a ->
                        val list =
                            all(a.window.decorView).filterIsInstance<ListView>().first {
                                it.id == R.id.widget_list
                            }
                        ready =
                            list.childCount > 0 &&
                                (0 until list.childCount).all { n ->
                                    all(list.getChildAt(n)).any { child ->
                                        child.id == R.id.agenda_week_day_0 && child.isShown
                                    }
                                }
                    }
                    ready
                }
                shot("weekly-agenda-light")
                s.onActivity { a ->
                    all(a.window.decorView)
                        .filterIsInstance<ListView>()
                        .first { it.id == R.id.widget_list }
                        .setSelection(13)
                }
                await("Late hourly grid visible") {
                    s.onActivity { a ->
                        all(a.window.decorView)
                            .filterIsInstance<ListView>()
                            .firstOrNull { it.id == R.id.widget_list }
                            ?.setSelection(13)
                    }
                    device.findObject(By.descContains("20 时")) != null ||
                        device.findObject(By.descContains("21 时")) != null
                }
                shot("weekly-agenda-evening")
                val target = device.findObject(By.res(context.packageName, "agenda_week_day_6"))
                assertNotNull(target)
                target.click()
                await("Chosen Sunday opened") {
                    var ok = false
                    s.onActivity { ok = it.screen == "agenda" && it.agendaDate == date.plusDays(6) }
                    ok
                }
                s.onActivity { it.setContentView(it.glassScene) }
                inst.waitForIdleSync()
                shot("widget-day-opened")
            }
        } finally {
            host.stopListening()
            host.deleteAppWidgetId(id)
            runBlocking { repo.removeSettingsWithPrefix("widget.$id.") }
        }
    }

    @Test
    fun previewUsesTheSameGridAndDarkModeRemainsReadable() = launch { s ->
        val snapshot =
            runBlocking { repo.snapshot() }
                .let { d ->
                    d.copy(
                        agendaEvents = d.agendaEvents.filter { it.id in saved.events },
                        agendaCompletions = emptyList(),
                    )
                }
        val light = AgendaWeekRenderer(snapshot, date, false, 320, 300, date).preview()
        val dark = AgendaWeekRenderer(snapshot, date, true, 320, 300, date).preview()
        assertTrue(light.width > 800)
        assertTrue(light.height > 300)
        assertFalse(light.sameAs(dark))
        File(folder, "agenda-grid-preview.png").outputStream().use {
            light.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        File(folder, "agenda-grid-preview-dark.png").outputStream().use {
            dark.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        s.onActivity { a ->
            a.vm.change(com.itimetable.lab.integration.RefreshScope.NONE) { setting("theme", "深色") }
        }
        await("Dark theme applied") {
            var ready = false
            s.onActivity { ready = it.data.settings["theme"] == "深色" }
            ready
        }
        SystemClock.sleep(500)
        s.onActivity { it.navigate("settings") }
        inst.waitForIdleSync()
        SystemClock.sleep(500)
        shot("settings-dark")
    }

    @Test
    fun applicationPagesRetainTheirScrollAndTouchOwnership() = launch { s ->
        for (page in
            listOf(
                "settings",
                "generalSettings",
                "appearance",
                "scheduleDisplay",
                "times",
                "agenda",
                "import",
                "dataHub",
                "remindersHub",
                "smartImport",
                "assistant",
                "widget",
                "about",
                "help",
                "agendaSettings",
            )) {
            s.onActivity { it.navigate(page) }
            inst.waitForIdleSync()
            s.onActivity { a ->
                all(a.root).filterIsInstance<InsetScrollView>().firstOrNull()?.let { scroll ->
                    scroll.fling(900)
                }
            }
            SystemClock.sleep(180)
            s.onActivity { a ->
                all(a.root).filterIsInstance<InsetScrollView>().forEach { scroll ->
                    assertTrue("Valid scroll on $page", scroll.scrollY >= 0)
                }
            }
        }
        s.onActivity { it.navigate("schools") }
        inst.waitForIdleSync()
        s.onActivity { a ->
            val list = a.root.findViewWithTag<ListView>("page_list")
            assertNotNull(list)
            list.setSelection(20)
        }
        inst.waitForIdleSync()
        s.onActivity { a -> a.navigate("settings") }
        inst.waitForIdleSync()
        s.onActivity { a -> a.navigate("schools") }
        inst.waitForIdleSync()
        SystemClock.sleep(300)
        s.onActivity { a ->
            assertTrue(a.root.findViewWithTag<ListView>("page_list").firstVisiblePosition >= 19)
        }
    }

    @Test
    fun titleHandoffIsReversibleAndStaysBelowFixedNavigation() = launch { s ->
        s.onActivity { it.navigate("settings") }
        inst.waitForIdleSync()
        SystemClock.sleep(450)
        shot("title-expanded")
        if (BuildConfig.CLASSIC_SCROLL) {
            var headerY = 0
            s.onActivity { a ->
                val scroll = a.root.findViewWithTag<InsetScrollView>("page_scroll")
                assertNull(a.root.findViewWithTag<View>("page_large_title"))
                assertEquals(0, scroll.contentClipTop)
                assertFalse(scroll.isVerticalScrollBarEnabled)
                val title = a.glassScene.chrome.findViewWithTag<View>("page_classic_title")
                val at = IntArray(2)
                title.getLocationOnScreen(at)
                headerY = at[1]
                scroll.scrollTo(0, a.dp(120))
                title.getLocationOnScreen(at)
                assertEquals(headerY, at[1])
            }
            shot("classic-title-fixed")
            device.swipe(540, 1450, 540, 700, 35)
            device.swipe(540, 650, 540, 1400, 35)
            s.onActivity { a ->
                val title = a.glassScene.chrome.findViewWithTag<View>("page_classic_title")
                val at = IntArray(2)
                title.getLocationOnScreen(at)
                assertEquals(headerY, at[1])
                a.root.findViewWithTag<InsetScrollView>("page_scroll").scrollTo(0, 0)
            }
            shot("classic-title-restored")
            return@launch
        }
        var before = 0f to 0f
        s.onActivity { a ->
            val scroll = a.root.findViewWithTag<InsetScrollView>("page_scroll")
            assertTrue(scroll.contentClipTop >= a.dp(68))
            scroll.scrollTo(0, a.dp(28))
            before =
                a.root.findViewWithTag<View>("page_large_title").alpha to
                    a.glassScene.chrome.findViewWithTag<View>("page_compact_title").alpha
        }
        inst.waitForIdleSync()
        shot("title-transition")
        s.onActivity { a ->
            val scroll = a.root.findViewWithTag<InsetScrollView>("page_scroll")
            scroll.scrollTo(0, a.dp(100))
            scroll.scrollTo(0, a.dp(28))
            assertEquals(
                before.first,
                a.root.findViewWithTag<View>("page_large_title").alpha,
                .001f,
            )
            assertEquals(
                before.second,
                a.glassScene.chrome.findViewWithTag<View>("page_compact_title").alpha,
                .001f,
            )
            scroll.scrollTo(0, a.dp(120))
            assertEquals(0f, a.root.findViewWithTag<View>("page_large_title").alpha, .001f)
            assertEquals(
                1f,
                a.glassScene.chrome.findViewWithTag<View>("page_compact_title").alpha,
                .001f,
            )
        }
        inst.waitForIdleSync()
        shot("title-collapsed")
        for (i in 0..2) {
            device.swipe(540, 1450, 540, 700, 55)
            SystemClock.sleep(150)
            device.swipe(540, 650, 540, 1400, 45)
            SystemClock.sleep(150)
        }
        s.onActivity { a -> a.root.findViewWithTag<InsetScrollView>("page_scroll").scrollTo(0, 0) }
        device.swipe(540, 650, 540, 1150, 65)
        SystemClock.sleep(800)
        shot("title-restored")
    }

    @Test
    fun shortContentAndBottomEdgeReturnWithoutStretchingText() = launch { s ->
        lateinit var scroll: InsetScrollView
        s.onActivity { a ->
            scroll =
                InsetScrollView(a).apply {
                    addView(
                        android.widget.TextView(a).apply { text = "示例内容" },
                        android.widget.FrameLayout.LayoutParams(-1, a.dp(30)),
                    )
                }
            a.setContentView(
                android.widget.FrameLayout(a).apply {
                    addView(
                        scroll,
                        android.widget.FrameLayout.LayoutParams(
                            a.dp(300),
                            a.dp(400),
                            Gravity.CENTER,
                        ),
                    )
                }
            )
        }
        inst.waitForIdleSync()
        fun drag(distance: Float) {
            s.onActivity {
                val now = SystemClock.uptimeMillis()
                for ((action, y) in
                    listOf(
                        MotionEvent.ACTION_DOWN to 250f,
                        MotionEvent.ACTION_MOVE to 250f + distance,
                    )) {
                    val event = MotionEvent.obtain(now, now + 40, action, 150f, y, 0)
                    scroll.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
        }
        fun release() {
            s.onActivity {
                val now = SystemClock.uptimeMillis()
                val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 150f, 300f, 0)
                scroll.dispatchTouchEvent(event)
                event.recycle()
            }
            SystemClock.sleep(800)
        }
        drag(240f)
        s.onActivity {
            if (BuildConfig.CLASSIC_SCROLL) {
                assertEquals(0f, scroll.getChildAt(0).translationY, 0f)
                assertEquals(View.OVER_SCROLL_IF_CONTENT_SCROLLS, scroll.overScrollMode)
            } else assertTrue(scroll.getChildAt(0).translationY > 0)
            assertEquals(1f, scroll.getChildAt(0).scaleY, 0f)
        }
        release()
        s.onActivity {
            assertEquals(0f, scroll.getChildAt(0).translationY, .5f)
            scroll.getChildAt(0).layoutParams =
                scroll.getChildAt(0).layoutParams.apply { height = 3000 }
        }
        inst.waitForIdleSync()
        s.onActivity { scroll.scrollTo(0, 10000) }
        drag(-240f)
        s.onActivity {
            if (BuildConfig.CLASSIC_SCROLL) assertEquals(0f, scroll.getChildAt(0).translationY, 0f)
            else assertTrue(scroll.getChildAt(0).translationY < 0)
        }
        release()
        s.onActivity {
            assertEquals(0f, scroll.getChildAt(0).translationY, .5f)
            it.setContentView(it.glassScene)
        }
    }
}
