package com.itimetable.lab

import android.graphics.*
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.Gson
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.intelligence.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit opt-in live suite. Sends synthetic data only and never writes user records. */
@RunWith(AndroidJUnit4::class)
class DeepSeekLiveTest {
    @Before
    fun requireExplicitLiveOptIn() {
        assumeTrue(
            "Live API calls require an explicit test argument",
            InstrumentationRegistry.getArguments().getString("allowLiveDeepSeek") == "true",
        )
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val evidence
        get() = File(context.getExternalFilesDir(null), "intelligence20-live").apply { mkdirs() }

    private data class Receipt(
        val requests: Int,
        val input: Int,
        val output: Int,
        val tools: List<String>,
        val detail: String,
    )

    private class LiveSession(key: String) {
        var requests = 0
        var input = 0
        var output = 0
        val tools = mutableListOf<String>()
        private val real = DeepSeekTransport(key)
        val client =
            DeepSeekClient(
                AiTransport { body ->
                    requests++
                    real.send(body).also { response ->
                        response["output"]?.asJsonArray?.forEach { item ->
                            if (
                                item.isJsonObject &&
                                    item.asJsonObject["type"]?.asString == "function_call"
                            )
                                tools += item.asJsonObject["name"].asString
                        }
                    }
                }
            ) {
                input += it.input
                output += it.output
            }
    }

    private fun session(): LiveSession {
        val key = ApiKeyVault(context).read()
        assertNotNull("Configure the API Key in the app before running the live suite", key)
        return LiveSession(key!!)
    }

    private fun receipt(name: String, s: LiveSession, detail: String) {
        File(evidence, name + ".json")
            .writeText(Gson().toJson(Receipt(s.requests, s.input, s.output, s.tools, detail)))
    }

    @Test
    fun textImportPreservesMissingFacts() = runBlocking {
        val s = session()
        val result =
            s.client.import(
                """
            这是专门生成的测试课表。课表名称：合成样例。
            高等数学：周一，第1-2节，第1-16周，教室A201，教师陈老师。
            设计基础：周五，第5-6节，学校尚未公布周次，教室和教师也没有提供。
            没有提供各节起止钟点，也没有提供首周周一日期。
        """
                    .trimIndent()
            )
        assertEquals(2, result.courses.size)
        val math = result.courses.first { it.name?.contains("数学") == true }
        assertEquals(1, math.meetings.single().day)
        assertEquals(1, math.meetings.single().startNode)
        assertEquals(2, math.meetings.single().endNode)
        assertEquals((1..16).toSet(), SmartImport.parseWeeks(math.meetings.single().weeks!!))
        val design = result.courses.first { it.name?.contains("设计") == true }
        assertTrue(design.meetings.single().weeks.isNullOrBlank())
        assertTrue(SmartImport.review(design).draft.meetings.isEmpty())
        assertNull(SmartImport.monday(result))
        assertTrue(SmartImport.times(result, 12).all { it.first.isBlank() && it.second.isBlank() })
        receipt(
            "text",
            s,
            "Two courses retained; missing weeks, clocks and first Monday remain unknown.",
        )
    }

    @Test
    fun screenshotImportReadsSyntheticWeekGrid() = runBlocking {
        val s = session()
        val bitmap = Bitmap.createBitmap(1000, 650, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            val p =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 34f
                }
            drawText("合成测试课表", 40f, 65f, p)
            p.textSize = 28f
            drawText("节次", 50f, 145f, p)
            drawText("周一", 255f, 145f, p)
            drawText("周三", 680f, 145f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            drawRect(30f, 100f, 970f, 550f, p)
            drawLine(180f, 100f, 180f, 550f, p)
            drawLine(580f, 100f, 580f, 550f, p)
            drawLine(30f, 175f, 970f, 175f, p)
            drawLine(30f, 360f, 970f, 360f, p)
            p.style = Paint.Style.FILL
            drawText("1-2节", 50f, 265f, p)
            drawText("3-4节", 50f, 450f, p)
            drawText("高等数学", 230f, 235f, p)
            drawText("第1-16周", 230f, 285f, p)
            drawText("A201", 230f, 330f, p)
            drawText("大学英语", 630f, 420f, p)
            drawText("第2-16双周", 630f, 470f, p)
            drawText("B302", 630f, 515f, p)
            drawText("未提供首周日期和具体钟点", 40f, 610f, p)
        }
        val bytes =
            ByteArrayOutputStream()
                .also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                .toByteArray()
        bitmap.recycle()
        val image = "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        val result = s.client.import("请根据图中星期列、节次行识别课程。", image)
        assertEquals(2, result.courses.size)
        val english = result.courses.first { it.name?.contains("英语") == true }.meetings.single()
        assertEquals(3, english.day)
        assertEquals(3, english.startNode)
        assertEquals(4, english.endNode)
        assertEquals(setOf(2, 4, 6, 8, 10, 12, 14, 16), SmartImport.parseWeeks(english.weeks!!))
        assertNull(SmartImport.monday(result))
        receipt(
            "vision",
            s,
            "Synthetic PNG grid recognized; columns, periods and even weeks checked.",
        )
    }

    @Test
    fun toolsAnswerAndDraftWithoutWritingData() = runBlocking {
        val s = session()
        val today = LocalDate.now()
        val table =
            Table(
                id = 900001,
                name = "合成样例",
                startDate = Rules.monday(today).toString(),
                nodes = 12,
            )
        val time = TimeTable(id = 1)
        val course =
            FullCourse(
                Course(900001, table.id, "测试数学", "#6E8EE8"),
                listOf(
                    CourseMeeting(
                        900001,
                        900001,
                        Meeting(day = today.dayOfWeek.value, startNode = 1, step = 2, room = "A201"),
                    )
                ),
            )
        val data =
            Snapshot(
                listOf(table),
                listOf(time),
                table,
                Style(),
                Rules.defaultTimes,
                listOf(course),
                emptyMap(),
            )
        val answer = TimetableAgent(s.client).ask("今天有哪些课程？请告诉我名称和教室。", data, today)
        assertTrue(answer.text.contains("测试数学"))
        assertTrue(s.tools.contains("read_schedule"))
        val free = TimetableAgent(s.client).ask("请查找今天14:00到18:00之间至少60分钟的空闲。", data, today)
        assertTrue(free.text.isNotBlank())
        assertTrue(s.tools.contains("find_free_slots"))
        val draft =
            TimetableAgent(s.client)
                .ask("请生成明天19:00-20:00的合成组会日程草稿，在A301，提前30分钟提醒。", data, today)
                .agenda
        assertNotNull(draft)
        assertEquals(today.plusDays(1).toString(), draft!!.startDate)
        assertEquals("19:00", draft.startTime)
        assertEquals("20:00", draft.endTime)
        assertEquals(30, draft.alarmAdvanceMinutes)
        assertTrue(s.tools.contains("draft_event"))
        receipt(
            "agent",
            s,
            "Read schedule, free slots and agenda draft tools exercised with an in-memory synthetic snapshot; no database writes.",
        )
    }
}
