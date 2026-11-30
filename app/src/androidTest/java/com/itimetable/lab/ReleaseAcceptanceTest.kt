package com.itimetable.lab

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.*
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReleaseAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var previous = emptyMap<String, String>()
    private var tableId = 0L
    private var idle = 0L
    private val evidence
        get() = File(context.getExternalFilesDir(null), "release-1.4.0").apply { mkdirs() }

    @Before
    fun setup() = runBlocking {
        idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 150
        repo.initialize()
        previous = repo.settings()
        repo.setting("liquidGlass", "true")
        val style = Style(itemHeight = 99, radius = 14, background = "#EBE6F5", showTeacher = false)
        tableId =
            repo.dao.insert(
                Table(
                    name = "发布检查课表",
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    styleJson = repo.gson.toJson(style),
                )
            )
        repo.setting("currentTable", tableId.toString())
    }

    @After
    fun cleanup() = runBlocking {
        repo.dao.deleteTable(tableId)
        repo.removeSetting("appearanceBefore140.$tableId")
        for (key in
            listOf("currentTable", "liquidGlass", "clockSeconds", "showEmpty", "emptyImage")) {
            previous[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
        Configurator.getInstance().waitForIdleTimeout = idle
    }

    private fun home(scenario: ActivityScenario<MainActivity>) {
        assertTrue(device.wait(Until.hasObject(By.desc("课表导航")), 10000))
        scenario.onActivity {
            it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun await(check: () -> Boolean) {
        val until = SystemClock.uptimeMillis() + 8000
        while (!check() && SystemClock.uptimeMillis() < until) SystemClock.sleep(50)
        assertTrue("Timed out waiting for state", check())
    }

    private fun views(view: View): List<View> =
        listOf(view) +
            if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
            else emptyList()

    private fun capture(name: String) {
        // Screenshot the rendered frame, rather than the previous screen's display list.
        SystemClock.sleep(180)
        assertTrue(device.takeScreenshot(File(evidence, name)))
    }

    private fun click(scenario: ActivityScenario<MainActivity>, text: String) {
        scenario.onActivity {
            var target: View =
                views(it.root).filterIsInstance<TextView>().first { label ->
                    label.text.toString() == text
                }
            while (!target.isClickable) target = target.parent as View
            assertTrue(target.performClick())
        }
    }

    @Test
    fun appearanceMigrationIsOnceAndPreservesBackgroundAndCustomOptions() = runBlocking {
        val name = "release-upgrade-${System.nanoTime()}.db"
        val storeFile = File(context.cacheDir, "$name.preferences_pb")
        val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store =
            PreferenceDataStoreFactory.create(scope = storeScope, produceFile = { storeFile })
        var isolated = Repository(context, name, store)
        try {
            val old =
                Style(
                    itemHeight = 91,
                    radius = 11,
                    itemAlpha = 56,
                    itemTextSize = 16,
                    itemCenterVertical = false,
                    background = "#AABBCC",
                    showTeacher = false,
                    showGrid = true,
                )
            isolated.dao.insert(TimeTable())
            val id =
                isolated.dao.insert(
                    Table(
                        name = "已有课表",
                        nodes = 16,
                        startDate = "2026-09-07",
                        styleJson = isolated.gson.toJson(old),
                    )
                )
            isolated.setting(
                "defaultTable",
                isolated.gson.toJson(
                    Table(name = "模板", nodes = 16, styleJson = isolated.gson.toJson(old))
                ),
            )
            isolated.initialize()
            val changed = isolated.dao.table(id)!!
            val applied = isolated.style(changed)
            assertEquals(63, applied.itemHeight)
            assertEquals(6, applied.radius)
            assertEquals(75, applied.itemAlpha)
            assertEquals(13, applied.itemTextSize)
            assertEquals(old.background, applied.background)
            assertEquals(old.showTeacher, applied.showTeacher)
            assertTrue(applied.showGrid)
            assertEquals("2026-09-07", changed.startDate)
            assertEquals(16, changed.nodes)
            val prefs = isolated.settings()
            assertEquals(
                old,
                isolated.gson.fromJson(prefs["appearanceBefore140.$id"], Style::class.java),
            )
            val template = isolated.gson.fromJson(prefs["defaultTable"], Table::class.java)
            assertEquals("模板", template.name)
            assertEquals(63, isolated.style(template).itemHeight)
            isolated.updateStyle(id) { itemHeight = 87 }
            isolated.db.close()
            isolated = Repository(context, name, store)
            isolated.initialize()
            assertEquals(
                "Upgrade must not reapply on every launch",
                87,
                isolated.style(isolated.dao.table(id)!!).itemHeight,
            )
        } finally {
            isolated.db.close()
            storeScope.coroutineContext[Job]!!.cancelAndJoin()
            context.deleteDatabase(name)
            storeFile.delete()
        }
    }

    @Test
    fun rapidAppearanceEditsDoNotLoseEachOthersFields() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            scenario.onActivity {
                it.saveStyle { itemHeight = 63 }
                it.saveStyle { radius = 6 }
                it.saveStyle { itemAlpha = 75 }
                it.setOption("clockSeconds", "true")
            }
            await {
                runBlocking {
                    val snapshot = repo.snapshot()
                    snapshot.style.itemHeight == 63 &&
                        snapshot.style.radius == 6 &&
                        snapshot.style.itemAlpha == 75 &&
                        snapshot.settings["clockSeconds"] == "true"
                }
            }
            assertEquals("#EBE6F5", runBlocking { repo.snapshot().style.background })
        }
    }

    @Test
    fun recommendedParametersAndUndoKeepNewBackground() {
        val old = runBlocking { repo.style(repo.dao.table(tableId)!!) }
        runBlocking { repo.setting("appearanceBefore140.$tableId", repo.gson.toJson(old)) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            scenario.onActivity {
                it.screen = "appearance"
                it.render()
            }
            click(scenario, "应用推荐参数")
            await {
                runBlocking {
                    repo.snapshot().style.itemHeight == 63 && repo.snapshot().style.itemAlpha == 75
                }
            }
            scenario.onActivity { it.saveStyle { background = "#DDEEFF" } }
            await { runBlocking { repo.snapshot().style.background == "#DDEEFF" } }
            click(scenario, "撤销本次推荐参数")
            await { runBlocking { repo.snapshot().style.itemHeight == 99 } }
            val restored = runBlocking { repo.snapshot().style }
            assertEquals("#DDEEFF", restored.background)
            assertEquals(14, restored.radius)
            assertFalse(restored.showTeacher)
        }
    }

    @Test
    fun wallpaperDecodesWithinBudgetAndReusesBitmap() {
        val file = File(context.cacheDir, "release-wallpaper-${System.nanoTime()}.png")
        val source = Bitmap.createBitmap(2400, 1600, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(181, 196, 225))
        file.outputStream().use { source.compress(Bitmap.CompressFormat.PNG, 100, it) }
        source.recycle()
        runBlocking { repo.updateStyle(tableId) { background = Uri.fromFile(file).toString() } }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                home(scenario)
                var bitmap: Bitmap? = null
                // Verify the decoded pixels are reused, independently of the aspect-preserving
                // Drawable that positions them on the page.
                val pixels =
                    WallpaperDrawable::class.java.getDeclaredField("bitmap").apply {
                        isAccessible = true
                    }
                fun decoded(activity: MainActivity) =
                    (activity.root.background as? WallpaperDrawable)?.let {
                        pixels.get(it) as Bitmap
                    }
                await {
                    scenario.onActivity { bitmap = decoded(it) }
                    bitmap != null
                }
                val first = bitmap!!
                assertTrue(first.width.toLong() * first.height <= 2_000_000)
                scenario.onActivity {
                    it.openGlassTab("settings")
                    it.openGlassTab("schedule")
                }
                await {
                    scenario.onActivity { bitmap = decoded(it) }
                    bitmap != null
                }
                assertSame("Revisiting the page should reuse the decoded pixels", first, bitmap)
                scenario.onActivity {
                    val canvasBitmap = Bitmap.createBitmap(48, 80, Bitmap.Config.ARGB_8888)
                    it.root.background.draw(Canvas(canvasBitmap))
                    canvasBitmap.recycle()
                    it.wallpaperLoader.evict(Uri.fromFile(file).toString())
                    it.applyTimetableBackground(
                        it.root,
                        Style(background = Uri.fromFile(file).toString()),
                    )
                    it.openGlassTab("settings")
                }
                SystemClock.sleep(250)
                scenario.onActivity {
                    assertEquals(
                        "A pending wallpaper must not overwrite a new page",
                        it.pageColor(),
                        (it.root.background as ColorDrawable).color,
                    )
                    it.applyTimetableBackground(
                        it.root,
                        Style(background = Uri.fromFile(file).toString()),
                    )
                    it.applyTimetableBackground(it.root, Style(background = "#ABCDEF"))
                }
                SystemClock.sleep(250)
                scenario.onActivity {
                    assertEquals(
                        Color.parseColor("#ABCDEF"),
                        (it.root.background as ColorDrawable).color,
                    )
                }
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun settingsHaveClearOwnersAndAllTopLevelPagesOpen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            scenario.onActivity { it.openGlassTab("settings") }
            scenario.onActivity {
                val labels =
                    views(it.root).filterIsInstance<TextView>().map { label ->
                        label.text.toString()
                    }
                for (group in listOf("课表", "显示与提醒", "数据与工具", "应用")) assertTrue(
                    labels.contains(group)
                )
                assertFalse(labels.contains("高级功能"))
            }
            capture("01-settings.png")
            click(scenario, "当前课表")
            scenario.onActivity {
                assertFalse(
                    views(it.root).filterIsInstance<TextView>().any { label ->
                        label.text.toString() == "课程格子高度"
                    }
                )
            }
            for (screen in
                listOf(
                    "appearanceHub",
                    "remindersHub",
                    "dataHub",
                    "appearance",
                    "scheduleDisplay",
                    "times",
                    "courses",
                    "tables",
                    "reminderSettings",
                    "advanced",
                    "generalSettings",
                    "about",
                    "help",
                    "widget",
                    "import",
                    "agenda",
                )) {
                scenario.onActivity {
                    it.screen = screen
                    it.render()
                    assertNotNull(it.root.findViewWithTag<View>("page_scroll"))
                }
            }
            scenario.onActivity {
                it.screen = "scheduleDisplay"
                it.render()
            }
            capture("02-course-display.png")
            scenario.onActivity {
                it.screen = "appearance"
                it.render()
            }
            capture("03-appearance.png")
        }
    }

    @Test
    fun emptyTimetableUsesLightGradientWithoutLegacyIllustration() {
        runBlocking {
            repo.updateStyle(tableId) {
                background = ""
                applyRecommendedCardAppearance()
            }
            // Even a legacy-enabled preference must never restore the bundled illustration.
            repo.setting("showEmpty", "true")
            repo.setting("emptyImage", "")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            home(scenario)
            scenario.onActivity {
                assertTrue(it.root.background is android.graphics.drawable.GradientDrawable)
                val schedule = it.root.findViewWithTag<ScheduleView>("schedule_view")
                assertFalse(
                    "No illustration is visible; the hidden creation control is allowed",
                    views(schedule).filterIsInstance<android.widget.ImageView>().any { image ->
                        image.visibility == View.VISIBLE
                    },
                )
            }
            capture("04-empty-gradient.png")
        }
    }
}
