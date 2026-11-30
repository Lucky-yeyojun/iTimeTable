package com.itimetable.lab

import android.content.res.Configuration
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.google.gson.JsonParser
import com.itimetable.lab.domain.BrowserMode
import com.itimetable.lab.ui.*
import java.io.File
import java.net.*
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** An isolated HTTP login checks live page state, not just a saved cookie or start URL. */
@RunWith(AndroidJUnit4::class)
class BrowserRotationTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private var previous: String? = null

    @Before fun setup() = runBlocking { previous = repo.settings()[BrowserMode.KEY] }

    @After
    fun cleanup() {
        device.setOrientationNatural()
        device.unfreezeRotation()
        runBlocking {
            previous?.let { repo.setting(BrowserMode.KEY, it) }
                ?: repo.removeSetting(BrowserMode.KEY)
        }
    }

    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12000
        while (!check() && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        assertTrue(label, check())
    }

    private fun js(s: ActivityScenario<MainActivity>, script: String): String {
        val latch = CountDownLatch(1)
        val value = AtomicReference<String>()
        s.onActivity { a ->
            a.webView!!.evaluateJavascript(script) {
                value.set(it)
                latch.countDown()
            }
        }
        assertTrue("JavaScript callback", latch.await(5, TimeUnit.SECONDS))
        val json = JsonParser.parseString(value.get())
        return if (json.isJsonNull) "null"
        else if (json.isJsonPrimitive) json.asString else json.toString()
    }

    @Test fun mobileLoginSurvivesPortraitLandscapeAndBack() = checkLogin(false)

    @Test fun desktopLoginSurvivesPortraitLandscapeAndBack() = checkLogin(true)

    @Test fun smartImportRoundTripPreservesLiveLoginAndHistory() {
        SessionFixture().use { server ->
            try {
                ActivityScenario.launch(MainActivity::class.java).use { s ->
                    assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
                    s.onActivity { it.schoolUrl = server.url + "/login"; it.navigate("web") }
                    await("Login form") { js(s, "!!document.getElementById('login')") == "true" }
                    js(s, "document.getElementById('login').submit()")
                    await("Logged in") { js(s, "document.title") == "已登录" }
                    js(s, "document.getElementById('courses').click()")
                    await("Timetable") { js(s, "document.title") == "课表页面" }
                    js(s, "window.smartRoundTrip='preserved'")
                    val count = server.documents.get()
                    lateinit var browser: WebView
                    s.onActivity { browser = it.webView!!; it.captureSmartWeb() }
                    await("Smart source page") { var ok = false; s.onActivity { ok = it.screen == "smartImport" }; ok }
                    s.onActivity { assertSame(browser, it.webView); it.back() }
                    await("Returned browser") { var ok = false; s.onActivity { ok = it.screen == "web" }; ok }
                    s.onActivity { assertSame(browser, it.webView) }
                    assertEquals("preserved", js(s, "window.smartRoundTrip"))
                    assertEquals(count, server.documents.get())
                }
            } finally {
                inst.runOnMainSync {
                    android.webkit.WebStorage.getInstance().deleteOrigin(server.url.removeSuffix(server.base))
                    CookieManager.getInstance().setCookie(server.url, server.key + "=; Max-Age=0; Path=" + server.base)
                }
                CookieManager.getInstance().flush()
            }
        }
    }

    private fun checkLogin(desktop: Boolean) {
        runBlocking { repo.setting(BrowserMode.KEY, desktop.toString()) }
        device.setOrientationNatural()
        SessionFixture().use { server ->
            try {
                ActivityScenario.launch(MainActivity::class.java).use { s ->
                    assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
                    s.onActivity { a ->
                        a.schoolName = "登录连续性验收"
                        a.schoolUrl = server.url + "/login"
                        a.navigate("web")
                    }
                    await("Local login form loaded") {
                        js(s, "!!document.getElementById('login')") == "true"
                    }
                    js(s, "document.getElementById('login').submit()")
                    await("POST login followed redirect") { js(s, "document.title") == "已登录" }
                    js(s, "document.getElementById('courses').click()")
                    await("Deep timetable page loaded") { js(s, "document.title") == "课表页面" }
                    val token = UUID.randomUUID().toString()
                    val encoded = repo.gson.toJson(token)
                    js(
                        s,
                        """(function(){
                        window.liveLogin=$encoded;
                        sessionStorage.setItem('${server.key}',$encoded);
                        localStorage.setItem('${server.key}',$encoded);
                        document.getElementById('note').value=$encoded;
                        history.replaceState(null,'',location.pathname+'?term=current#editing');
                        window.scrollTo(0,900);
                        return true;
                    })()""",
                    )
                    lateinit var activity: MainActivity
                    lateinit var browser: WebView
                    lateinit var url: String
                    var historySize = 0
                    s.onActivity {
                        activity = it
                        browser = it.webView!!
                        url = browser.url!!
                        historySize = browser.copyBackForwardList().size
                        assertTrue(historySize >= 3)
                        assertEquals(desktop, browser.settings.useWideViewPort)
                    }
                    await("Scrolled page") {
                        var y = 0
                        s.onActivity { y = it.webView!!.scrollY }
                        y > 0
                    }
                    val requests = server.documents.get()
                    var userAgent = ""
                    s.onActivity { userAgent = it.webView!!.settings.userAgentString }
                    for (orientation in
                        listOf(
                            Configuration.ORIENTATION_LANDSCAPE,
                            Configuration.ORIENTATION_PORTRAIT,
                        )) {
                        if (orientation == Configuration.ORIENTATION_LANDSCAPE)
                            device.setOrientationLeft()
                        else device.setOrientationNatural()
                        await("Device orientation changed") {
                            var actual = 0
                            s.onActivity { actual = it.resources.configuration.orientation }
                            actual == orientation
                        }
                        SystemClock.sleep(250)
                        s.onActivity {
                            assertSame("Rotation keeps the Activity", activity, it)
                            assertSame("Rotation keeps the live WebView", browser, it.webView)
                            assertEquals(url, it.webView!!.url)
                            assertEquals(historySize, it.webView!!.copyBackForwardList().size)
                            assertEquals(userAgent, it.webView!!.settings.userAgentString)
                            assertTrue("Scroll is preserved", it.webView!!.scrollY > 0)
                            assertTrue(it.webView!!.width > 0 && it.webView!!.height > 0)
                        }
                        assertEquals(
                            "No document request on rotation",
                            requests,
                            server.documents.get(),
                        )
                        assertEquals("No login resubmission", 1, server.posts.get())
                        assertEquals(token, js(s, "window.liveLogin"))
                        assertEquals(token, js(s, "sessionStorage.getItem('${server.key}')"))
                        assertEquals(token, js(s, "localStorage.getItem('${server.key}')"))
                        assertEquals(token, js(s, "document.getElementById('note').value"))
                        assertTrue(js(s, "document.cookie").contains(server.key + "=session"))
                        val dir =
                            File(context.getExternalFilesDir(null), "browser-rotation-acceptance")
                                .apply { mkdirs() }
                        assertTrue(
                            device.takeScreenshot(
                                File(
                                    dir,
                                    "${if (desktop) "desktop" else "mobile"}-$orientation.png",
                                )
                            )
                        )
                    }
                    js(
                        s,
                        "sessionStorage.removeItem('${server.key}');localStorage.removeItem('${server.key}');true",
                    )
                }
            } finally {
                inst.runOnMainSync {
                    android.webkit.WebStorage.getInstance()
                        .deleteOrigin(server.url.removeSuffix(server.base))
                    CookieManager.getInstance()
                        .setCookie(server.url, "${server.key}=; Max-Age=0; Path=${server.base}")
                }
                CookieManager.getInstance().flush()
            }
        }
    }

    @Test
    fun otherScreensStillRecreateAndRestoreTheirNavigation() {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
            lateinit var before: MainActivity
            s.onActivity {
                before = it
                it.openGlassTab("settings")
            }
            device.setOrientationLeft()
            await("Settings restored in landscape") {
                var restored = false
                s.onActivity {
                    restored =
                        it !== before &&
                            it.screen == "settings" &&
                            it.resources.configuration.orientation ==
                                Configuration.ORIENTATION_LANDSCAPE
                }
                restored
            }
            assertNotNull(device.wait(Until.findObject(By.text("设置")), 7000))
            device.setOrientationNatural()
        }
    }

    private class SessionFixture : AutoCloseable {
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val key = "rotation_" + UUID.randomUUID().toString().replace("-", "")
        val base = "/$key"
        val url = "http://127.0.0.1:${socket.localPort}$base"
        val documents = AtomicInteger()
        val posts = AtomicInteger()
        @Volatile private var active = true
        private val worker =
            Thread(
                    {
                        while (active) {
                            try {
                                socket.accept().use { serve(it) }
                            } catch (_: java.io.IOException) {
                                if (!active) break
                            }
                        }
                    },
                    "itimetable-login-fixture",
                )
                .apply {
                    isDaemon = true
                    start()
                }

        private fun serve(client: Socket) {
            client.soTimeout = 3000
            val input = client.getInputStream().bufferedReader(Charsets.UTF_8)
            val request = input.readLine()?.split(' ') ?: return
            if (request.size < 2) return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            repeat(length) { input.read() }
            val path = request[1].substringBefore('?')
            var status = "200 OK"
            var extra = ""
            val body =
                when (path) {
                    "$base/login" -> {
                        documents.incrementAndGet()
                        "<title>登录页</title><form id='login' method='post' action='$base/session'><input name='user' value='example'><button>登录</button></form>"
                    }
                    "$base/session" -> {
                        documents.incrementAndGet()
                        if (request[0] == "POST") posts.incrementAndGet()
                        status = "302 Found"
                        extra =
                            "Set-Cookie: $key=session; Path=$base\r\nLocation: $base/private/home\r\n"
                        ""
                    }
                    "$base/private/home",
                    "$base/private/timetable" -> {
                        documents.incrementAndGet()
                        if (headers["cookie"]?.contains("$key=session") != true) {
                            status = "302 Found"
                            extra = "Location: $base/login\r\n"
                            ""
                        } else if (path.endsWith("/home"))
                            "<title>已登录</title><a id='courses' href='$base/private/timetable?term=current'>课表</a>"
                        else
                            "<title>课表页面</title><input id='note'><div style='height:6000px'>合成课表页面</div>"
                    }
                    else -> {
                        status = "204 No Content"
                        ""
                    }
                }
            val bytes =
                (if (body.isEmpty()) ""
                    else
                        "<!doctype html><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>$body")
                    .toByteArray(Charsets.UTF_8)
            client.getOutputStream().apply {
                write(
                    "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n${extra}Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII)
                )
                write(bytes)
                flush()
            }
        }

        override fun close() {
            active = false
            socket.close()
            worker.join(2000)
        }
    }
}
