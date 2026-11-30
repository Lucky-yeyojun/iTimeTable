package com.itimetable.lab

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.google.gson.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.intelligence.*
import com.itimetable.lab.ui.*
import java.io.*
import java.net.*
import java.time.LocalDate
import java.util.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class IntelligenceDeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val repo
        get() = (context.applicationContext as LabApplication).repository

    private val keys =
        listOf("currentTable", "theme", "liquidGlass", "mergeAgendaCourses", "aiEnabled")
    private val usage
        get() = context.getSharedPreferences("intelligence_usage", Context.MODE_PRIVATE)

    private val checkpoint
        get() = File(context.cacheDir, "intelligence20-checkpoint.json")

    private val evidence
        get() =
            File(context.getExternalFilesDir(null), "intelligence20-acceptance").apply { mkdirs() }

    private data class Saved(
        val prefs: Map<String, String>,
        val token: String,
        val draft: String?,
        val usageKeys: Set<String>,
        val day: String?,
        val count: Int,
        val input: Long,
        val output: Long,
        var table: Long = 0,
        var time: Long = 0,
    )

    private lateinit var saved: Saved

    private fun persist() = checkpoint.writeText(repo.gson.toJson(saved))

    private suspend fun restore(old: Saved) {
        val imported =
            repo.dao.tables().filter { t ->
                repo.dao.importBatches(t.id).any { it.id == old.token }
            }
        val timeIds = imported.map { it.timeTableId } + old.time
        imported.forEach { repo.dao.deleteTable(it.id) }
        repo.dao
            .table(old.table)
            ?.takeIf { it.name == "智能体验验收" }
            ?.let { repo.dao.deleteTable(it.id) }
        timeIds
            .filter { it > 0 }
            .distinct()
            .forEach { id ->
                if (repo.dao.tables().none { it.timeTableId == id }) repo.dao.deleteTimeTable(id)
            }
        repo.dao
            .agendaEvents()
            .filter { it.details.note == old.token }
            .forEach { repo.dao.deleteAgendaEvent(it.id) }
        keys.forEach { key ->
            old.prefs[key]?.let { repo.setting(key, it) } ?: repo.removeSetting(key)
        }
        val draftFile = File(context.noBackupFilesDir, "intelligence-draft")
        if (old.draft == null) draftFile.delete()
        else
            draftFile.writeBytes(android.util.Base64.decode(old.draft, android.util.Base64.NO_WRAP))
        val edit = usage.edit()
        for (key in listOf("day", "count", "input", "output")) edit.remove(key)
        if ("day" in old.usageKeys) edit.putString("day", old.day)
        if ("count" in old.usageKeys) edit.putInt("count", old.count)
        if ("input" in old.usageKeys) edit.putLong("input", old.input)
        if ("output" in old.usageKeys) edit.putLong("output", old.output)
        edit.commit()
        repo.removeSetting("appearanceBefore140." + old.table)
    }

    @Before
    fun setup() = runBlocking {
        repo.initialize()
        if (checkpoint.exists())
            restore(repo.gson.fromJson(checkpoint.readText(), Saved::class.java))
        val draft =
            File(context.noBackupFilesDir, "intelligence-draft").takeIf { it.exists() }?.readBytes()
        saved =
            Saved(
                repo.settings().filterKeys { it in keys },
                "ui20-" + UUID.randomUUID(),
                draft?.let { android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) },
                usage.all.keys,
                usage.getString("day", null),
                usage.getInt("count", 0),
                usage.getLong("input", 0),
                usage.getLong("output", 0),
            )
        persist()
        saved.time =
            repo.dao.insert(
                TimeTable(name = "智能体验验收", timesJson = repo.encodeTimes(Rules.defaultTimes))
            )
        persist()
        saved.table =
            repo.dao.insert(
                Table(
                    name = "智能体验验收",
                    timeTableId = saved.time,
                    startDate = Rules.monday(LocalDate.now()).toString(),
                    nodes = 12,
                )
            )
        persist()
        repo.saveCourse(
            repo.dao.table(saved.table)!!,
            CourseDraft(
                name = "高等数学",
                meetings =
                    mutableListOf(
                        Meeting(
                            day = LocalDate.now().dayOfWeek.value,
                            room = "A201",
                            teacher = "陈老师",
                        )
                    ),
            ),
        )
        repo.setting("currentTable", saved.table.toString())
        repo.setting("theme", "浅色")
        repo.setting("liquidGlass", "true")
        repo.setting("mergeAgendaCourses", "false")
        repo.setting("aiEnabled", "false")
    }

    @After
    fun cleanup() {
        device.setOrientationNatural()
        device.unfreezeRotation()
        runBlocking { restore(saved) }
        checkpoint.delete()
    }

    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 12000
        while (!check() && SystemClock.uptimeMillis() < end) SystemClock.sleep(80)
        assertTrue(label, check())
    }

    private fun launch(block: (ActivityScenario<MainActivity>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertNotNull(device.wait(Until.findObject(By.desc("课表导航")), 12000))
            scenario.onActivity {
                it.vm.intelligence.apply {
                    sourceText = ""
                    sourceName = ""
                    imageFile = null
                    imported = null
                    showReview = false
                    turns.clear()
                    answer = null
                    status = ""
                    question = ""
                }
            }
            block(scenario)
        }
    }

    private fun views(root: View): List<View> =
        listOf(root) +
            if (root is android.view.ViewGroup)
                (0 until root.childCount).flatMap { views(root.getChildAt(it)) }
            else emptyList()

    private fun click(s: ActivityScenario<MainActivity>, text: String) {
        s.onActivity {
            val view =
                (views(it.glassScene) + WindowInspector.getGlobalWindowViews().flatMap(::views))
                    .filterIsInstance<TextView>()
                    .firstOrNull { v -> v.text.toString() == text && v.isShown }
            assertNotNull("Control " + text, view)
            view!!.performClick()
        }
        inst.waitForIdleSync()
    }

    private fun shot(name: String) {
        inst.waitForIdleSync()
        SystemClock.sleep(300)
        assertTrue(device.takeScreenshot(File(evidence, name + ".png")))
    }

    private fun modelText(text: String): JsonObject =
        JsonObject().apply {
            addProperty("status", "completed")
            add(
                "output",
                JsonArray().apply {
                    add(
                        JsonObject().apply {
                            addProperty("type", "message")
                            add(
                                "content",
                                JsonArray().apply {
                                    add(
                                        JsonObject().apply {
                                            addProperty("type", "output_text")
                                            addProperty("text", text)
                                        }
                                    )
                                },
                            )
                        }
                    )
                },
            )
            add("usage", JsonParser.parseString("""{"input_tokens":40,"output_tokens":20}"""))
        }

    @Test
    fun smartSpreadsheetXmlWorksOnAndroidAndRejectsEntities() {
        fun archive(xml: String): ByteArray {
            val out = ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
                zip.write(xml.toByteArray())
                zip.closeEntry()
            }
            return out.toByteArray()
        }
        val xml =
            """<worksheet><sheetData><row r="3"><c r="B3" t="inlineStr"><is><t>合成数学</t></is></c></row></sheetData><mergeCells><mergeCell ref="B3:B4"/></mergeCells></worksheet>"""
        val source = SmartSpreadsheets.options(archive(xml), "课表.xlsx").single().text
        assertTrue(SmartSourceText.display(source).contains("合成数学"))
        assertEquals(
            3,
            JsonParser.parseString(source).asJsonObject["rowNumbers"].asJsonArray[0].asInt,
        )
        val bad = """<!DOCTYPE x [<!ENTITY e SYSTEM "file:///unreadable-fixture">]><worksheet/>"""
        assertTrue(runCatching { SmartSpreadsheets.options(archive(bad), "课表.xlsx") }.isFailure)
    }

    @Test
    fun courseCorrectionAdaptsToImeInsetsAndKeepsSaveVisible() = launch { s ->
        s.onActivity { a -> a.editSmartCourse(SmartImport.example().courses.first()) {} }
        assertNotNull(device.wait(Until.findObject(By.text("校对课程")), 5000))
        lateinit var decor: View
        lateinit var scroll: ScrollView
        var originalHeight = 0
        var originalInsets: androidx.core.view.WindowInsetsCompat? = null
        s.onActivity { a ->
            val field =
                WindowInspector.getGlobalWindowViews()
                    .flatMap(::views)
                    .filterIsInstance<EditText>()
                    .first { it.tag == "ai_input:课程名称" && it.isShown }
            decor = field.rootView
            scroll = field.parent.parent as ScrollView
            originalHeight = scroll.layoutParams.height
            originalInsets = androidx.core.view.ViewCompat.getRootWindowInsets(decor)
            val simulated =
                androidx.core.view.WindowInsetsCompat.Builder(
                        originalInsets ?: androidx.core.view.WindowInsetsCompat.CONSUMED
                    )
                    .setInsets(
                        androidx.core.view.WindowInsetsCompat.Type.ime(),
                        androidx.core.graphics.Insets.of(0, 0, 0, a.dp(260)),
                    )
                    .setVisible(androidx.core.view.WindowInsetsCompat.Type.ime(), true)
                    .build()
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(decor, simulated)
            assertTrue(
                "Input area shrinks for IME insets",
                scroll.layoutParams.height < originalHeight,
            )
        }
        inst.waitForIdleSync()
        shot("10-correction-insets")
        s.onActivity {
            val save =
                views(decor).filterIsInstance<TextView>().first { it.text.toString() == "保留这些信息" }
            val rect = Rect()
            assertTrue(save.getGlobalVisibleRect(rect))
            assertTrue("Save remains fully visible", rect.height() >= save.height - 1)
            androidx.core.view.ViewCompat.dispatchApplyWindowInsets(
                decor,
                originalInsets ?: androidx.core.view.WindowInsetsCompat.CONSUMED,
            )
            assertEquals(originalHeight, scroll.layoutParams.height)
        }
        click(s, "保留这些信息")
    }

    @Test
    fun importHomeSettingsAndDraftSurviveRotation() = launch { s ->
        s.onActivity { it.startSmartImport() }
        assertNotNull(device.wait(Until.findObject(By.text("一张课表，就够了")), 5000))
        shot("01-import-light")
        s.onActivity {
            val state = it.vm.intelligence
            state.sourceText = "数学 周一 1-2节 1-16周"
            it.render()
        }
        device.setOrientationLeft()
        await("Draft survives landscape") {
            var ok = false
            s.onActivity { ok = it.vm.intelligence.sourceText.contains("数学") }
            ok
        }
        device.setOrientationNatural()
        s.onActivity { it.navigate("aiSettings") }
        assertNotNull(device.wait(Until.findObject(By.text("让课表更懂你")), 5000))
        s.onActivity { a ->
            val input =
                views(a.root).filterIsInstance<EditText>().first {
                    it.contentDescription?.contains("API Key") == true
                }
            assertFalse(input.isSaveEnabled)
            ApiKeyVault(context).read()?.let { stored ->
                val summary = a.root.findViewWithTag<TextView>("ai_saved_key")
                assertTrue(
                    "Saved Key has a masked summary",
                    summary.text.toString() == "已保存 · " + ApiKeyVault.masked(stored),
                )
            }
        }
        shot("02-settings-light")
    }

    @Test
    fun screenshotCropProducesAnAttachment() = launch { s ->
        val file = File(context.cacheDir, "smart-fixture-" + saved.token + ".png")
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            val p =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 30f
                }
            drawText("课程表", 30f, 60f, p)
            drawText("周一  数学  1–2 节  第1–16周", 30f, 160f, p)
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        try {
            s.onActivity {
                it.startSmartImport()
                it.readSmartImage(android.net.Uri.fromFile(file))
            }
            assertNotNull(device.wait(Until.findObject(By.text("保留课表区域")), 5000))
            shot("03-crop")
            click(s, "使用所选区域")
            await("Cropped file attached") {
                var path: String? = null
                s.onActivity { path = it.vm.intelligence.imageFile }
                path?.let { File(it).exists() } == true
            }
            s.onActivity { a ->
                a.vm.intelligence.imageFile?.let { File(it).delete() }
                a.vm.intelligence.imageFile = null
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun realHttpImportAndPartialSaveAreVisibleAndComplete() {
        HttpFixture { _, _ -> 200 to modelText(Gson().toJson(SmartImport.example())).toString() }
            .use { server ->
                launch { s ->
                    s.onActivity {
                        it.startSmartImport("数学 周一1-2节；英语 周三3-4节；设计 周五5-6节")
                        it.vm.intelligence.transportFactory = {
                            DeepSeekTransport("fixture-key-only", server.url)
                        }
                    }
                    click(s, "开始识别课表")
                    assertNotNull(device.wait(Until.findObject(By.text("准备好你的新学期")), 12000))
                    s.onActivity { it.vm.intelligence.token = saved.token }
                    shot("04-review-light")
                    click(s, "导入全部 3 门课程")
                    await("Partial import committed once") {
                        runBlocking { repo.dao.importBatch(saved.token) != null }
                    }
                    await("First Monday reminder appears") {
                        device.findObject(By.desc("完善智能导入课表")) != null
                    }
                    val batch = runBlocking { repo.dao.importBatch(saved.token)!! }
                    val courses = runBlocking { repo.dao.courses(batch.tableId) }
                    assertEquals(3, courses.size)
                    assertEquals(2, courses.sumOf { it.sessions.size })
                    assertEquals(1, server.requests.size)
                    shot("05-imported-missing-date")
                    s.onActivity { it.navigate("smartStatus") }
                    assertNotNull(device.wait(Until.findObject(By.text("让时间准确对应")), 5000))
                    shot("06-complete-information")
                }
            }
    }

    @Test
    fun mondayPickerAndMissingWeekCanBeCompleted() = launch { s ->
        s.onActivity {
            it.openSmartReview(SmartImport.example())
            it.vm.intelligence.token = saved.token
        }
        assertNotNull(device.wait(Until.findObject(By.desc("设置首周周一日期")), 5000))
        device.findObject(By.desc("设置首周周一日期")).click()
        val monday = Rules.monday(LocalDate.now())
        val cell = device.wait(Until.findObject(By.text(monday.dayOfMonth.toString())), 5000)
        assertNotNull(cell)
        cell.click()
        await("Monday explicitly confirmed") {
            var ok = false
            s.onActivity { ok = it.vm.intelligence.mondayConfirmed }
            ok
        }
        s.onActivity { a ->
            val source = a.vm.intelligence.imported!!
            a.editSmartCourse(source.courses[2]) { edited ->
                a.vm.intelligence.imported =
                    source.copy(courses = source.courses.toMutableList().apply { set(2, edited) })
                a.vm.intelligence.changed()
            }
        }
        assertNotNull(device.wait(Until.findObject(By.text("校对课程")), 5000))
        s.onActivity {
            val input =
                WindowInspector.getGlobalWindowViews()
                    .flatMap(::views)
                    .filterIsInstance<EditText>()
                    .first { v -> v.tag == "ai_input:周次 1" }
            input.setText("2-17")
        }
        click(s, "保留这些信息")
        click(s, "导入全部 3 门课程")
        await("Completed import") {
            runBlocking { repo.dao.importBatch(saved.token)?.mondayConfirmed == true }
        }
        val table = runBlocking { repo.dao.importBatch(saved.token)!!.tableId }
        assertEquals(3, runBlocking { repo.dao.courses(table).sumOf { it.sessions.size } })
    }

    @Test
    fun assistantDraftRequiresUserSave() {
        val count = AtomicInteger()
        val date = LocalDate.now().plusDays(2).toString()
        HttpFixture { _, _ ->
                if (count.getAndIncrement() == 0)
                    200 to
                        JsonObject()
                            .apply {
                                addProperty("status", "completed")
                                add(
                                    "output",
                                    JsonArray().apply {
                                        add(
                                            JsonObject().apply {
                                                addProperty("type", "function_call")
                                                addProperty("name", "draft_event")
                                                addProperty("call_id", "event1")
                                                addProperty(
                                                    "arguments",
                                                    JsonObject()
                                                        .apply {
                                                            addProperty("title", "小组讨论")
                                                            addProperty("date", date)
                                                            addProperty("start", "19:00")
                                                            addProperty("end", "20:00")
                                                            addProperty("remindMinutes", 30)
                                                        }
                                                        .toString(),
                                                )
                                            }
                                        )
                                    },
                                )
                            }
                            .toString()
                else 200 to modelText("已整理一条小组讨论日程，请确认日期、时间与提醒后保存。").toString()
            }
            .use { server ->
                launch { s ->
                    val before = runBlocking { repo.dao.agendaEvents().size }
                    s.onActivity {
                        it.navigate("assistant")
                        it.vm.intelligence.question = "后天19点小组讨论，20点结束，提前30分钟提醒"
                        it.vm.intelligence.transportFactory = {
                            DeepSeekTransport("fixture-key-only", server.url)
                        }
                        it.render()
                    }
                    device.findObject(By.desc("发送给课表助手")).click()
                    assertNotNull(device.wait(Until.findObject(By.text("校对日程")), 12000))
                    assertEquals(before, runBlocking { repo.dao.agendaEvents().size })
                    shot("07-assistant-draft")
                    click(s, "校对日程")
                    assertNotNull(device.wait(Until.findObject(By.desc("关闭添加日程")), 5000))
                    s.onActivity { it.agendaDraft.note = saved.token }
                    click(s, "保存")
                    await("Only explicit save writes the agenda") {
                        runBlocking {
                            repo.dao.agendaEvents().any { it.details.note == saved.token }
                        }
                    }
                    assertEquals(before + 1, runBlocking { repo.dao.agendaEvents().size })
                    assertEquals(2, server.requests.size)
                }
            }
    }

    @Test
    fun cancellationKeepsInputAndDoesNotImport() {
        val gate = CountDownLatch(1)
        HttpFixture(gate) { _, _ ->
                200 to modelText(Gson().toJson(SmartImport.example())).toString()
            }
            .use { server ->
                launch { s ->
                    s.onActivity {
                        it.startSmartImport("保留这段课表文字")
                        it.vm.intelligence.transportFactory = {
                            DeepSeekTransport("fixture-key-only", server.url)
                        }
                    }
                    click(s, "开始识别课表")
                    await("Request reached local HTTP fixture") { server.requests.isNotEmpty() }
                    click(s, "取消")
                    await("Cancellation released request") {
                        var done = false
                        s.onActivity { done = !it.vm.intelligence.busy }
                        done
                    }
                    s.onActivity { assertEquals("保留这段课表文字", it.vm.intelligence.sourceText) }
                    assertNull(runBlocking { repo.dao.importBatch(saved.token) })
                    gate.countDown()
                }
            }
    }

    @Test
    fun errorsAndTimeoutsAreSafeAndActionable() = runBlocking {
        HttpFixture { _, _ -> 401 to """{"error":{"message":"fixture"}}""" }
            .use { server ->
                val failure =
                    runCatching {
                            DeepSeekClient(DeepSeekTransport("fixture-key-only", server.url))
                                .import("数学")
                        }
                        .exceptionOrNull()
                assertTrue(failure is AiHttpException)
                assertTrue(failure!!.message!!.contains("API Key"))
                assertFalse(failure.message!!.contains("fixture-key-only"))
            }
        val gate = CountDownLatch(1)
        HttpFixture(gate) { _, _ -> 200 to modelText("{}").toString() }
            .use { server ->
                assertTrue(
                    runCatching {
                            DeepSeekClient(
                                    DeepSeekTransport("fixture-key-only", server.url, 200, 200)
                                )
                                .import("数学")
                        }
                        .isFailure
                )
                gate.countDown()
            }
    }

    @Test
    fun vaultEncryptsAndExcludesPlainKeyFromBackup() {
        val namespace = "intelligence-test-" + System.nanoTime()
        val vault = ApiKeyVault(context, namespace)
        try {
            vault.save("fixture-key-for-encryption")
            val file = File(context.noBackupFilesDir, namespace + "-key")
            assertTrue(file.isFile)
            assertFalse(
                String(file.readBytes(), Charsets.UTF_8).contains("fixture-key-for-encryption")
            )
            assertEquals("fixture-key-for-encryption", vault.read())
            vault.clear()
            assertNull(vault.read())
        } finally {
            vault.clear()
        }
    }

    @Test
    fun darkAssistantAndReviewStayReadable() {
        runBlocking { repo.setting("theme", "深色") }
        launch { s ->
            s.onActivity { it.navigate("assistant") }
            assertNotNull(device.wait(Until.findObject(By.text("腾出时间，做喜欢的事")), 5000))
            shot("08-assistant-dark")
            s.onActivity { it.openSmartReview(SmartImport.example()) }
            assertNotNull(device.wait(Until.findObject(By.text("准备好你的新学期")), 5000))
            s.onActivity { a ->
                val title =
                    views(a.root).filterIsInstance<TextView>().first {
                        it.text.toString() == "准备好你的新学期"
                    }
                assertTrue(
                    "Dark heading contrast",
                    androidx.core.graphics.ColorUtils.calculateContrast(
                        title.currentTextColor,
                        0xff252732.toInt(),
                    ) >= 4.5,
                )
            }
            shot("09-review-dark")
        }
    }

    private class HttpFixture(
        private val gate: CountDownLatch? = null,
        private val handler: (Int, JsonObject) -> Pair<Int, String>,
    ) : Closeable {
        private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:" + server.localPort + "/responses"
        val requests = java.util.concurrent.CopyOnWriteArrayList<JsonObject>()
        private val sockets = java.util.concurrent.CopyOnWriteArrayList<Socket>()
        private val thread =
            Thread {
                    while (!server.isClosed) {
                        val socket =
                            try {
                                server.accept()
                            } catch (_: IOException) {
                                break
                            }
                        sockets.add(socket)
                        Thread {
                                try {
                                    socket.use { s ->
                                        val input = s.getInputStream()
                                        fun line(): String {
                                            val out = ByteArrayOutputStream()
                                            while (true) {
                                                val b = input.read()
                                                if (b < 0 || b == 10) break
                                                require(out.size() < 8192)
                                                out.write(b)
                                            }
                                            return out.toString("UTF-8").trimEnd('\r')
                                        }
                                        line()
                                        val headers = mutableMapOf<String, String>()
                                        while (true) {
                                            val l = line()
                                            if (l.isEmpty()) break
                                            headers[l.substringBefore(':').lowercase()] =
                                                l.substringAfter(':').trim()
                                        }
                                        val size = headers["content-length"]!!.toInt()
                                        require(size in 1..8 * 1024 * 1024)
                                        val bytes = ByteArray(size)
                                        var read = 0
                                        while (read < size) {
                                            val n = input.read(bytes, read, size - read)
                                            if (n < 0) throw EOFException()
                                            read += n
                                        }
                                        val body =
                                            JsonParser.parseString(String(bytes, Charsets.UTF_8))
                                                .asJsonObject
                                        val index = requests.size
                                        requests.add(body)
                                        gate?.await(15, TimeUnit.SECONDS)
                                        val (status, text) = handler(index, body)
                                        val output = text.toByteArray(Charsets.UTF_8)
                                        s.getOutputStream().apply {
                                            write(
                                                ("HTTP/1.1 " +
                                                        status +
                                                        " OK\r\nContent-Type: application/json\r\nContent-Length: " +
                                                        output.size +
                                                        "\r\nConnection: close\r\n\r\n")
                                                    .toByteArray()
                                            )
                                            write(output)
                                            flush()
                                        }
                                    }
                                } catch (_: Exception) {
                                    /* Cancellation closes the client socket. */
                                }
                            }
                            .apply {
                                isDaemon = true
                                start()
                            }
                    }
                }
                .apply {
                    isDaemon = true
                    start()
                }

        override fun close() {
            gate?.countDown()
            server.close()
            synchronized(sockets) { sockets.forEach { runCatching { it.close() } } }
            thread.join(1000)
        }
    }
}
