package com.itimetable.lab

import android.appwidget.*
import android.content.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.*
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
class AgendaDayDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val date = LocalDate.now().plusYears(3)
    private val prefix = "桌面检查-"
    private val owned = mutableListOf<Long>()
    private val keys =
        listOf(
            AgendaDayLayout.SHOW_COMPLETED,
            AgendaCompletionRules.MODE_KEY,
            AgendaCompletionRules.RETENTION_KEY,
            "theme",
        )
    private lateinit var prefs: Map<String, String>
    private var idle = 0L
    private var done = 0L
    private var recurring = 0L
    private val folder
        get() = File(context.getExternalFilesDir(null), "agenda-day-acceptance").apply { mkdirs() }

    private val checkpoint
        get() = File(context.cacheDir, "agenda-day-recovery.json")

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists()) {
            val old =
                repo.gson.fromJson<Map<String, String>>(
                    checkpoint.readText(),
                    object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type,
                )
            keys.forEach { k -> old[k]?.let { repo.setting(k, it) } ?: repo.removeSetting(k) }
        }
        val testHost = AppWidgetHost(context, 210026)
        if (android.os.Build.VERSION.SDK_INT >= 26)
            testHost.appWidgetIds.forEach { repo.removeSettingsWithPrefix("widget.$it.") }
        testHost.deleteHost()
        // Restore only records made by an interrupted run of this class.
        repo.dao
            .agendaEvents()
            .filter {
                it.details.title.startsWith(prefix) &&
                    (it.details.note == "agenda-day-owned" || it.details.title == "${prefix}快速新增")
            }
            .forEach { repo.dao.deleteAgendaEvent(it.id) }
        prefs = repo.settings().filterKeys { it in keys }
        checkpoint.writeText(repo.gson.toJson(prefs))
        idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 100
        repo.setting(AgendaDayLayout.SHOW_COMPLETED, "false")
        repo.setting(AgendaCompletionRules.MODE_KEY, "KEEP")
        repo.setting(AgendaCompletionRules.RETENTION_KEY, "0")
        repo.setting("theme", "浅色")
        for (n in 0..11) owned +=
            repo.saveAgenda(
                AgendaDraft(
                    title = "${prefix}待办$n",
                    note = "agenda-day-owned",
                    startDate = "$date",
                    endDate = "$date",
                    startTime = LocalTime.of(7 + n, 0).toString(),
                    endTime = LocalTime.of(8 + n, 0).toString(),
                )
            )
        done =
            repo.saveAgenda(
                AgendaDraft(
                    title = "${prefix}已完成",
                    note = "agenda-day-owned",
                    startDate = "$date",
                    endDate = "$date",
                )
            )
        owned += done
        repo.setAgendaCompleted(done, date, true)
        recurring =
            repo.saveAgenda(
                AgendaDraft(
                    title = "${prefix}每日",
                    note = "agenda-day-owned",
                    startDate = "$date",
                    endDate = "$date",
                    startTime = "20:00",
                    endTime = "21:00",
                    repeat = "DAILY",
                )
            )
        owned += recurring
        owned +=
            repo.saveAgenda(
                AgendaDraft(
                    title = "${prefix}明日",
                    note = "agenda-day-owned",
                    startDate = "${date.plusDays(1)}",
                    endDate = "${date.plusDays(1)}",
                )
            )
    }

    @After
    fun cleanup() = runBlocking {
        inst.runOnMainSync {
            Stage.values()
                .filter { it != Stage.DESTROYED }
                .flatMap { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(it) }
                .distinct()
                .filter { it is MainActivity || it is QuickAgendaActivity }
                .forEach { it.finish() }
        }
        repo.dao
            .agendaEvents()
            .filter { it.id in owned || it.details.title == "${prefix}快速新增" }
            .forEach { repo.dao.deleteAgendaEvent(it.id) }
        keys.forEach { k -> prefs[k]?.let { repo.setting(k, it) } ?: repo.removeSetting(k) }
        checkpoint.delete()
        SystemRefresh.update(context)
        Configurator.getInstance().waitForIdleTimeout = idle
    }

    private fun all(v: View): List<View> =
        listOf(v) +
            if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else emptyList()

    private fun await(label: String, condition: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 15000
        fun ready() = runCatching(condition).getOrDefault(false)
        while (!ready() && SystemClock.uptimeMillis() < until) SystemClock.sleep(80)
        if (!ready()) shot("failure-${label.hashCode()}")
        assertTrue(label, ready())
    }

    private fun shot(name: String) {
        inst.waitForIdleSync()
        SystemClock.sleep(350)
        device.takeScreenshot(File(folder, "$name.png"))
    }

    private fun quick(): QuickAgendaActivity? {
        var a: QuickAgendaActivity? = null
        inst.runOnMainSync {
            a =
                ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<QuickAgendaActivity>()
                    .firstOrNull()
        }
        return a
    }

    private inner class Host(val activity: MainActivity, val id: Int, val view: AppWidgetHostView) {
        fun ui(action: () -> Unit) = inst.runOnMainSync(action)

        fun nodes() = all(view)

        fun list() = nodes().filterIsInstance<ListView>().first { it.id == R.id.widget_list }

        fun click(id: Int) = ui { nodes().first { it.id == id }.performClick() }

        fun text(value: String): Boolean {
            var found = false
            ui { found = nodes().filterIsInstance<TextView>().any { it.text.toString() == value } }
            return found
        }

        fun position(n: Int) = ui { list().setSelection(n) }

        fun count(): Int {
            var n = 0
            ui { n = list().count }
            return n
        }

        fun refresh() = runBlocking { SystemRefresh.update(context, reminders = false) }
    }

    private fun host(block: (Host) -> Unit) {
        val host = AppWidgetHost(context, 210026)
        val manager = AppWidgetManager.getInstance(context)
        val id = host.allocateAppWidgetId()
        var activity: MainActivity? = null
        try {
            inst.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
            try {
                assertTrue(
                    manager.bindAppWidgetIdIfAllowed(
                        id,
                        ComponentName(context, AgendaDayWidget::class.java),
                    )
                )
            } finally {
                inst.uiAutomation.dropShellPermissionIdentity()
            }
            runBlocking { repo.setting("widget.$id.selectedDate", "$date") }
            activity =
                inst.startActivitySync(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ) as MainActivity
            val a = activity
            await("App ready") {
                var ready = false
                inst.runOnMainSync {
                    ready = runCatching { a.data.tables.isNotEmpty() }.getOrDefault(false)
                }
                ready
            }
            lateinit var view: AppWidgetHostView
            inst.runOnMainSync {
                view = host.createView(a, id, manager.getAppWidgetInfo(id))
                a.setContentView(
                    FrameLayout(a).apply {
                        setBackgroundColor(0xffe9edf4.toInt())
                        addView(
                            view,
                            FrameLayout.LayoutParams(a.dp(336), a.dp(430), Gravity.CENTER),
                        )
                    }
                )
                host.startListening()
                view.updateAppWidgetSize(Bundle(), 336, 430, 336, 430)
            }
            val h = Host(a, id, view)
            h.refresh()
            await("Native day collection loaded") { h.count() >= 13 && h.text("${prefix}待办0") }
            block(h)
        } finally {
            host.stopListening()
            host.deleteAppWidgetId(id)
            runBlocking { repo.removeSettingsWithPrefix("widget.$id.") }
            activity?.let { a -> inst.runOnMainSync { a.finish() } }
        }
    }

    @Test
    fun nativeCollectionScrollsAndDateControlsDoNotOpenTheApp() = host { h ->
        shot("day-pending")
        val collection = device.findObject(By.res(context.packageName, "widget_list"))
        repeat(5) { collection.swipe(Direction.UP, .85f) }
        await("Late day is scrollable") { h.text("${prefix}每日") }
        h.click(R.id.widget_day_next)
        await("Tomorrow selected") {
            runBlocking {
                repo.settings()["widget.${h.id}.selectedDate"] == date.plusDays(1).toString()
            }
        }
        await("Tomorrow rows replace today") { h.text("${prefix}明日") }
        h.click(R.id.widget_day_previous)
        await("Selected day restored") { h.text("${prefix}待办0") }
        h.click(R.id.widget_day_today)
        await("Live today restored") {
            runBlocking { repo.settings()["widget.${h.id}.selectedDate"] == "" }
        }
        assertNull(quick())
    }

    @Test
    fun completedItemsAreOptInAndCanCollapseOrUndoWithoutChangingFutureInstances() = host { h ->
        h.position(h.count() - 1)
        SystemClock.sleep(200)
        assertFalse(h.text("${prefix}已完成"))
        runBlocking { repo.setting(AgendaDayLayout.SHOW_COMPLETED, "true") }
        h.refresh()
        await("Completed section included") { h.count() >= 15 }
        h.position(h.count() - 1)
        await("Completed event appears at the bottom") { h.text("${prefix}已完成") }
        shot("day-completed")
        h.ui { h.nodes().first { it.id == R.id.widget_completed_heading }.performClick() }
        await("Section collapsed") {
            runBlocking { repo.settings()["widget.${h.id}.completedCollapsed"] == "true" }
        }
        await("Collapsed list no longer shows completed event") { !h.text("${prefix}已完成") }
        h.position(h.count() - 1)
        await("Collapsed heading still visible") { h.text("已完成 (1) ›") }
        h.ui { h.nodes().first { it.id == R.id.widget_completed_heading }.performClick() }
        await("Expanded again") {
            runBlocking { repo.settings()["widget.${h.id}.completedCollapsed"] == "false" }
        }
        h.position(h.count() - 1)
        await("Checkbox available") { h.text("${prefix}已完成") }
        h.ui {
            h.nodes()
                .first { it.id == R.id.widget_done && it.contentDescription == "撤销完成：${prefix}已完成" }
                .performClick()
        }
        await("Undo persisted without opening app") {
            runBlocking { repo.dao.agendaCompletion(done, date.toString()) == null }
        }
        runBlocking { AgendaCompletion.toggle(context, recurring, date) }
        h.refresh()
        assertNull(
            runBlocking { repo.dao.agendaCompletion(recurring, date.plusDays(1).toString()) }
        )
        h.click(R.id.widget_day_next)
        await("Next date persisted") {
            runBlocking {
                repo.settings()["widget.${h.id}.selectedDate"] == date.plusDays(1).toString()
            }
        }
        await("Future recurring instance remains pending") {
            h.position(h.count().coerceAtLeast(1) - 1)
            var pending = false
            h.ui { pending = h.nodes().any { it.contentDescription == "完成：${prefix}每日" } }
            pending
        }
    }

    @Test
    fun widgetPlusOpensOnlyQuickEditorAndKeepsDraftAcrossRecreation() = host { h ->
        h.click(R.id.widget_add)
        await("Quick editor opened") {
            quick() != null && device.findObject(By.desc("日程名称")) != null
        }
        val first = quick()!!
        inst.runOnMainSync {
            assertTrue(
                all(first.window.decorView).filterIsInstance<TextView>().any {
                    it.contentDescription == "开始日期 日期选择" &&
                        it.text
                            .toString()
                            .contains(
                                date.format(
                                    java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d")
                                )
                            )
                }
            )
        }
        device.findObject(By.desc("日程名称")).text = "${prefix}快速新增"
        device.findObject(By.desc("日程位置")).text = "图书馆"
        inst.runOnMainSync { first.recreate() }
        await("Draft survives recreation") {
            quick()?.let { a ->
                var found = false
                inst.runOnMainSync {
                    found =
                        all(a.window.decorView).filterIsInstance<EditText>().any {
                            it.text.toString() == "${prefix}快速新增"
                        }
                }
                found
            } == true
        }
        shot("quick-editor")
        device.findObject(By.text("添加日程")).click()
        await("Quick editor closes after saving") { quick() == null }
        val event = runBlocking {
            repo.dao.agendaEvents().single { it.details.title == "${prefix}快速新增" }
        }
        assertEquals("$date", event.details.startDate)
        assertEquals("图书馆", event.details.location)
        assertEquals(
            1,
            runBlocking { repo.dao.agendaEvents().count { it.details.title == "${prefix}快速新增" } },
        )
    }

    @Test
    fun standaloneQuickEditorValidatesAndReturnsToLauncherOnSave() {
        device.pressHome()
        val launcher =
            context.packageManager
                .resolveActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
                )!!
                .activityInfo
                .packageName
        await("Launcher is visible before adding") { device.currentPackageName == launcher }
        val a =
            inst.startActivitySync(
                Intent(context, QuickAgendaActivity::class.java)
                    .putExtra("agendaDate", "$date")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as QuickAgendaActivity
        await("Floating editor ready") { device.findObject(By.text("添加日程")) != null }
        device.findObject(By.text("添加日程")).click()
        await("Blank title is rejected") { device.findObject(By.text("请输入日程名称")) != null }
        device.findObject(By.desc("日程名称")).text = "${prefix}快速新增"
        shot("quick-on-desktop")
        device.findObject(By.text("添加日程")).click()
        await("Returned directly to launcher") {
            device.currentPackageName == launcher && a.isDestroyed
        }
        assertEquals(
            1,
            runBlocking { repo.dao.agendaEvents().count { it.details.title == "${prefix}快速新增" } },
        )
    }

    @Test
    fun quickCancelKeepsDraftUntilExplicitDiscardAndDoesNotWrite() {
        device.pressHome()
        inst.startActivitySync(
            Intent(context, QuickAgendaActivity::class.java)
                .putExtra("agendaDate", "$date")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        await("Editor ready") { device.findObject(By.desc("日程名称")) != null }
        device.findObject(By.desc("日程名称")).text = "${prefix}不保存"
        device.findObject(By.desc("取消新建日程")).click()
        await("Dirty draft prompts") { device.findObject(By.text("继续编辑")) != null }
        device.findObject(By.text("继续编辑")).click()
        await("Continue editing retains the title") {
            device.findObject(By.text("${prefix}不保存")) != null
        }
        device.findObject(By.desc("取消新建日程")).click()
        await("Discard confirmation reopened") { device.findObject(By.text("放弃")) != null }
        device.findObject(By.text("放弃")).click()
        await("Discard closes editor") { quick() == null }
        assertTrue(
            runBlocking { repo.dao.agendaEvents().none { it.details.title == "${prefix}不保存" } }
        )
    }

    @Test
    fun nativeDaySupportsSmallAndDarkSizesAndControlledClockRefresh() = host { h ->
        for ((w, height) in listOf(200 to 240, 336 to 480)) {
            h.ui {
                h.view.layoutParams =
                    h.view.layoutParams.apply {
                        width = h.activity.dp(w)
                        this.height = h.activity.dp(height)
                    }
                h.view.updateAppWidgetSize(Bundle(), w, height, w, height)
            }
            runBlocking { repo.setting("widget.${h.id}.dark", "true") }
            h.refresh()
            await("Controls survive resizing") {
                var ok = false
                h.ui {
                    ok =
                        h.nodes().any { it.id == R.id.widget_add && it.isShown } &&
                            h.list().height > 0 &&
                            (h.nodes().first { it.id == R.id.widget_title } as TextView)
                                .currentTextColor == android.graphics.Color.WHITE
                }
                ok
            }
            shot("day-dark-${w}x$height")
        }
        runBlocking {
            repo.removeSetting("widget.${h.id}.selectedDate")
            Widgets.update(context, repo, repo.snapshot(), date, widgetIds = setOf(h.id))
        }
        await("Controlled today rows visible") { h.text("${prefix}待办0") }
        runBlocking {
            Widgets.update(
                context,
                repo,
                repo.snapshot(),
                date.plusDays(1),
                widgetIds = setOf(h.id),
            )
        }
        await("Header and collection both advance") { h.text("${prefix}明日") }
        h.ui {
            assertEquals(
                "${date.plusDays(1).monthValue}月${date.plusDays(1).dayOfMonth}日 周${Rules.dayNames[date.plusDays(1).dayOfWeek.value-1]}",
                (h.nodes().first { it.id == R.id.widget_title } as TextView).text.toString(),
            )
        }
    }

    @Test
    fun settingsControlPersistsVisibilityWithoutChangingStoredCompletion() {
        val a =
            inst.startActivitySync(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as MainActivity
        await("Main ready") {
            var ready = false
            inst.runOnMainSync {
                ready = runCatching { a.data.tables.isNotEmpty() }.getOrDefault(false)
            }
            ready
        }
        inst.runOnMainSync { a.navigate("agendaSettings") }
        await("Visibility setting is visible") { device.findObject(By.text("显示已完成日程")) != null }
        device.findObject(By.text("显示已完成日程")).click()
        await("Visibility menu opened") { device.findObject(By.desc("选择 显示，移至底部")) != null }
        device.findObject(By.desc("选择 显示，移至底部")).click()
        await("Setting persisted") {
            runBlocking { repo.settings()[AgendaDayLayout.SHOW_COMPLETED] == "true" }
        }
        assertNotNull(runBlocking { repo.dao.agendaCompletion(done, date.toString()) })
        shot("day-settings")
    }

    private fun pickerNodes(): List<View> {
        var views = emptyList<View>()
        val read = {
            views =
                android.view.inspector.WindowInspector.getGlobalWindowViews().flatMap { all(it) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) read() else inst.runOnMainSync { read() }
        return views
    }

    private fun openDesktopEditor(): QuickAgendaActivity {
        device.pressHome()
        val a =
            inst.startActivitySync(
                Intent(context, QuickAgendaActivity::class.java)
                    .putExtra("agendaDate", date.toString())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as QuickAgendaActivity
        await("Desktop form ready") { device.findObject(By.desc("开始日期 日期选择")) != null }
        return quick() ?: a
    }

    @Test
    fun dateCapsulesUseCompactCalendarAndSupportMonthWheels() {
        openDesktopEditor()
        device.findObject(By.desc("开始日期 日期选择")).click()
        await("Shared compact calendar opened") { device.findObject(By.desc("切换年月")) != null }
        assertTrue(pickerNodes().none { it is DatePicker || it is TimePicker })
        device.findObject(By.desc("切换年月")).click()
        await("Year and month wheels opened") {
            pickerNodes().filterIsInstance<IosWheel>().size == 2
        }
        inst.runOnMainSync {
            val month = pickerNodes().filterIsInstance<IosWheel>().single { it.label == "选择月份" }
            month.setValue(date.monthValue)
        }
        device.findObject(By.desc("完成年月选择")).click()
        device.findObject(By.desc("下个月")).click()
        val chosen = date.withDayOfMonth(1).plusMonths(1)
        await("Next month is visible") { device.findObject(By.desc("选择日期 $chosen")) != null }
        shot("desktop-date-calendar")
        device.findObject(By.desc("选择日期 $chosen")).click()
        await("Date capsule updated") {
            device.findObject(By.desc("开始日期 日期选择"))?.text ==
                chosen.format(java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d"))
        }
        assertEquals(
            chosen.format(java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d")),
            device.findObject(By.desc("结束日期 日期选择")).text,
        )
        device.findObject(By.desc("取消新建日程")).click()
        await("Confirm draft discard") { device.findObject(By.text("放弃")) != null }
        device.findObject(By.text("放弃")).click()
        await("Date edit discarded") { quick() == null }
    }

    @Test
    fun timeWheelsFollowGestureAndCommitOnlyConfirmedValues() {
        openDesktopEditor()
        val before = device.findObject(By.desc("开始时间 时间选择")).text
        device.findObject(By.desc("开始时间 时间选择")).click()
        await("Native app wheels opened") {
            pickerNodes().filterIsInstance<IosWheel>().any { it.label == "小时" }
        }
        assertTrue(pickerNodes().none { it is TimePicker })
        var original = 0
        inst.runOnMainSync {
            original = pickerNodes().filterIsInstance<IosWheel>().single { it.label == "小时" }.value
        }
        val wheel = device.findObject(By.desc("小时"))
        wheel.swipe(if (original == 23) Direction.DOWN else Direction.UP, .45f)
        await("Hour wheel responds to a real swipe") {
            pickerNodes().filterIsInstance<IosWheel>().single { it.label == "小时" }.value != original
        }
        device.findObject(By.desc("取消时间选择")).click()
        assertEquals(before, device.findObject(By.desc("开始时间 时间选择")).text)
        for ((name, hour) in listOf("开始" to 11, "结束" to 12)) {
            device.findObject(By.desc(name + "时间 时间选择")).click()
            await("Time wheels visible") { pickerNodes().filterIsInstance<IosWheel>().size == 2 }
            val wheels = pickerNodes().filterIsInstance<IosWheel>()
            inst.runOnMainSync {
                wheels.single { it.label == "小时" }.setValue(hour)
                wheels.single { it.label == "分钟" }.setValue(35)
            }
            shot("desktop-time-wheel-$name")
            await("Time confirmation is fully visible") {
                val button = device.findObject(By.desc("完成时间选择")) ?: return@await false
                val bounds = button.visibleBounds
                bounds.height() >= context.dp(40) && bounds.bottom <= device.displayHeight
            }
            device.findObject(By.desc("完成时间选择")).click()
            await("Time committed") {
                device.findObject(By.desc(name + "时间 时间选择"))?.text == "$hour:35"
            }
        }
        device.findObject(By.desc("日程名称")).text = "${prefix}快速新增"
        device.findObject(By.text("添加日程")).click()
        await("Desktop save complete") { quick() == null }
        val d = runBlocking {
            repo.dao.agendaEvents().single { it.details.title == "${prefix}快速新增" }.details
        }
        assertEquals("11:35", d.startTime)
        assertEquals("12:35", d.endTime)
    }

    @Test
    fun allDayHidesTimeCapsulesAndPickerDismissKeepsDraft() {
        runBlocking { repo.setting("theme", "深色") }
        val a = openDesktopEditor()
        assertTrue(a.darkTheme())
        device.findObject(By.desc("日程名称")).text = "${prefix}不保存"
        device.findObject(By.desc("开始日期 日期选择")).click()
        await("Calendar visible") { device.findObject(By.desc("切换年月")) != null }
        device.pressBack()
        await("Calendar closed") { device.findObject(By.desc("切换年月")) == null }
        assertNotNull(device.findObject(By.text("${prefix}不保存")))
        device.findObject(By.desc("开始时间 时间选择")).click()
        await("Dark time wheels visible") { pickerNodes().filterIsInstance<IosWheel>().size == 2 }
        shot("desktop-time-dark")
        device.findObject(By.desc("取消时间选择")).click()
        inst.runOnMainSync {
            all(a.window.decorView)
                .filterIsInstance<IosToggle>()
                .single { it.contentDescription == "全天" }
                .performClick()
        }
        await("All day removes time controls") {
            device.findObject(By.desc("开始时间 时间选择")) == null &&
                device.findObject(By.desc("结束时间 时间选择")) == null
        }
        assertNotNull(device.findObject(By.desc("开始日期 日期选择")))
        shot("desktop-all-day")
        device.findObject(By.desc("取消新建日程")).click()
        await("Confirm draft discard") { device.findObject(By.text("放弃")) != null }
        device.findObject(By.text("放弃")).click()
        await("All day draft discarded") { quick() == null }
    }
}
