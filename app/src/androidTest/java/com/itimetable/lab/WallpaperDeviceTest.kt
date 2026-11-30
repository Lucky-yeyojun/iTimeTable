package com.itimetable.lab

import android.graphics.*
import android.net.Uri
import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.SystemRefresh
import com.itimetable.lab.ui.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class WallpaperDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private data class Saved(val prefs: Map<String, String>, var table: Long = 0)

    private lateinit var saved: Saved
    private val keys = listOf("currentTable", "theme", "reduceMotion")
    private val checkpoint
        get() = File(context.cacheDir, "wallpaper-test-checkpoint.json")

    private val fixture
        get() = File(context.cacheDir, "wallpaper-circle-fixture.png")

    private val folder
        get() = File(context.getExternalFilesDir(null), "motion-acceptance").apply { mkdirs() }

    private fun persist() {
        checkpoint.writeText(repo.gson.toJson(saved))
    }

    private suspend fun restore(s: Saved) {
        if (repo.dao.table(s.table)?.name == "图片取景示例") {
            repo.dao.deleteTable(s.table)
            repo.removeSetting("appearanceBefore140.${s.table}")
            repo.removeSetting("wallpaper.${s.table}")
        }
        keys.forEach { k -> s.prefs[k]?.let { repo.setting(k, it) } ?: repo.removeSetting(k) }
    }

    private fun source(): Bitmap =
        Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888).also { b ->
            val c = Canvas(b)
            c.drawColor(0xffe7edf8.toInt())
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = 0xff6388db.toInt()
            c.drawCircle(800f, 450f, 100f, p)
            p.color = 0xffefb4c9.toInt()
            c.drawRect(160f, 200f, 460f, 700f, p)
            p.color = 0xff86c9ba.toInt()
            c.drawRect(1140f, 200f, 1440f, 700f, p)
        }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists())
            restore(repo.gson.fromJson(checkpoint.readText(), Saved::class.java))
        saved = Saved(repo.settings().filterKeys { it in keys })
        persist()
        saved.table = repo.dao.insert(Table(name = "图片取景示例"))
        persist()
        repo.setting("currentTable", saved.table.toString())
        repo.setting("theme", "浅色")
        repo.setting("reduceMotion", "false")
        val b = source()
        fixture.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        b.recycle()
    }

    @After
    fun cleanup() = runBlocking {
        restore(saved)
        fixture.delete()
        checkpoint.delete()
        SystemRefresh.update(context)
    }

    private fun all(v: View): List<View> =
        listOf(v) +
            (if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) }
            else emptyList())

    private fun crop() =
        WindowInspector.getGlobalWindowViews()
            .flatMap(::all)
            .filterIsInstance<WallpaperCropView>()
            .firstOrNull { it.isShown }

    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12000
        while (!check() && SystemClock.uptimeMillis() < end) SystemClock.sleep(70)
        assertTrue(label, check())
    }

    private fun shot(name: String) {
        SystemClock.sleep(500)
        device.takeScreenshot(File(folder, "$name.png"))
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            await("App loaded") {
                var ok = false
                s.onActivity { ok = it.data.table.id == saved.table }
                ok
            }
            block(s)
        }
    }

    @Test
    fun drawableKeepsCircleRoundInPortraitAndLandscape() {
        val image = source()
        for ((w, h) in listOf(360 to 640, 640 to 360)) {
            val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val d = WallpaperDrawable(image, WallpaperFraming())
            d.setBounds(0, 0, w, h)
            d.draw(Canvas(output))
            var left = w
            var right = 0
            var top = h
            var bottom = 0
            for (y in 0 until h) for (x in 0 until w) if (
                output.getPixel(x, y) == 0xff6388db.toInt()
            ) {
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
            }
            assertTrue(right > left)
            assertEquals((right - left).toFloat(), (bottom - top).toFloat(), 2f)
            output.recycle()
        }
        image.recycle()
    }

    @Test
    fun framingCanBeMovedRestoredAcrossRecreationAndSaved() = launch { s ->
        s.onActivity {
            it.navigate("appearance")
            it.editWallpaper(Uri.fromFile(fixture))
        }
        await("Wallpaper crop opened") {
            var ok = false
            inst.runOnMainSync {
                ok = crop()?.let { it.isLaidOut && it.width > 0 && it.height > 0 } == true
            }
            ok
        }
        SystemClock.sleep(400)
        inst.runOnMainSync {
            val view = crop()!!
            val now = SystemClock.uptimeMillis()
            for ((action, x) in
                listOf(
                    MotionEvent.ACTION_DOWN to 300f,
                    MotionEvent.ACTION_MOVE to 420f,
                    MotionEvent.ACTION_UP to 420f,
                )) {
                val e = MotionEvent.obtain(now, now + 20, action, x, view.height / 2f, 0)
                view.dispatchTouchEvent(e)
                e.recycle()
            }
            assertTrue(view.framing.x < .5f)
        }
        // Use a real system-injected pinch with sufficient span, after presentation and
        // the previous gesture have ended. Tiny immediate synthetic spans are below the
        // platform scaling threshold on this density.
        SystemClock.sleep(500)
        val cropTarget = device.wait(Until.findObject(By.desc("背景图片取景，拖动位置，双指缩放")), 5000)
        assertNotNull(cropTarget)
        cropTarget.pinchOpen(.85f)
        inst.runOnMainSync {
            val view = crop()!!
            assertTrue("A system-injected pinch zooms the photo", view.framing.zoom > 1f)
            view.performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD,
                null,
            )
            assertTrue(view.framing.x.isFinite() && view.framing.x in 0f..1f)
            assertTrue(view.framing.zoom > 1f)
        }
        shot("wallpaper-framing")
        var expected = WallpaperFraming()
        inst.runOnMainSync { expected = crop()!!.framing }
        s.recreate()
        await("Wallpaper framing restored") {
            var ok = false
            inst.runOnMainSync { ok = crop()?.framing == expected }
            ok
        }
        val save = device.wait(Until.findObject(By.text("保存")), 5000)
        assertNotNull(save)
        save.click()
        await("Framing saved") {
            runBlocking { repo.style(repo.dao.table(saved.table)!!).wallpaperZoom == expected.zoom }
        }
        await("Updated framing displayed") {
            var ok = false
            s.onActivity {
                ok =
                    it.data.style.wallpaperZoom == expected.zoom &&
                        it.data.style.background == Uri.fromFile(fixture).toString()
            }
            ok
        }
        s.onActivity { a ->
            assertNull(a.vm.wallpaperEdit)
            assertEquals(fixture.toURI().scheme, Uri.parse(a.data.style.background).scheme)
        }
        s.onActivity { it.navigate("schedule") }
        SystemClock.sleep(600)
        shot("wallpaper-applied")
    }

    @Test
    fun cancellingFramingKeepsThePreviousBackground() = launch { s ->
        val original = runBlocking { repo.style(repo.dao.table(saved.table)!!) }
        s.onActivity { it.editWallpaper(Uri.fromFile(fixture)) }
        await("Wallpaper crop opened") {
            var ok = false
            inst.runOnMainSync { ok = crop() != null }
            ok
        }
        device.wait(Until.findObject(By.desc("关闭背景图片取景")), 5000).click()
        device.wait(Until.findObject(By.text("放弃并关闭")), 5000).click()
        inst.waitForIdleSync()
        assertEquals(
            original.background,
            runBlocking { repo.style(repo.dao.table(saved.table)!!).background },
        )
    }
}
