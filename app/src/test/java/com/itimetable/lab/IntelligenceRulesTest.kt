package com.itimetable.lab

import com.google.gson.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.intelligence.*
import java.time.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class IntelligenceRulesTest {
    @org.junit.Test
    fun periodRangeLabelsDoNotCrashOrInventClockTimes() {
        val source =
            com.itimetable.lab.domain.SmartImport.read(
                """{"periods":[{"node":"1-2节","start":null,"end":null}],"courses":[{"name":"数学","meetings":[{"day":"周三","startNode":"1-2节","weeks":"1-16"}]}]}"""
            )
        org.junit.Assert.assertEquals("1-2节", source.periods.single().label)
        org.junit.Assert.assertTrue(
            com.itimetable.lab.domain.SmartImport.times(source, 12).all {
                it.first.isBlank() && it.second.isBlank()
            }
        )
        org.junit.Assert.assertEquals(3, source.courses.single().meetings.single().day)
        org.junit.Assert.assertEquals(2, source.courses.single().meetings.single().endNode)
        org.junit.Assert.assertEquals(
            1,
            com.itimetable.lab.domain.SmartImport.review(source.courses.single())
                .draft
                .meetings
                .size,
        )
    }

    @org.junit.Test
    fun unrecognizedCoordinatesRemainInCourseNotes() {
        val source =
            com.itimetable.lab.domain.SmartImport.read(
                """{"courses":[{"name":"研究讨论","meetings":[{"day":"另行通知","startNode":"待定","endNode":null,"weeks":"1-16"}]}]}"""
            )
        org.junit.Assert.assertTrue(source.courses.single().note!!.contains("另行通知"))
        org.junit.Assert.assertTrue(
            com.itimetable.lab.domain.SmartImport.review(source.courses.single())
                .draft
                .meetings
                .isEmpty()
        )
    }

    @org.junit.Test
    fun savedKeySummaryOnlyRevealsEdges() {
        val sample = "sk-demo-private-middle-tail"
        val masked = com.itimetable.lab.intelligence.ApiKeyVault.masked(sample)
        org.junit.Assert.assertEquals("sk-d••••••••tail", masked)
        org.junit.Assert.assertFalse(masked.contains("private"))
        org.junit.Assert.assertEquals(
            "••••••••",
            com.itimetable.lab.intelligence.ApiKeyVault.masked("short"),
        )
    }

    @Test
    fun differentRoomsAndTeachersArePreservedPerMeeting() {
        val source =
            SmartCourse(
                "研讨",
                meetings =
                    listOf(
                        SmartMeeting(1, 1, 2, "1-16", room = "A101", teacher = "甲"),
                        SmartMeeting(3, 3, 4, "1-16", room = "B202", teacher = "乙"),
                    ),
            )
        val result = SmartImport.review(source)
        assertEquals(listOf("A101", "B202"), result.draft.meetings.map { it.room })
        assertEquals(listOf("甲", "乙"), result.draft.meetings.map { it.teacher })
        assertTrue(result.missing.isEmpty())
    }

    private val date = LocalDate.of(2026, 11, 30)

    private fun source(m: SmartMeeting = SmartMeeting(1, 1, 2, "1-16")) =
        SmartCourse("线性代数", meetings = listOf(m))

    private fun snapshot(times: List<Pair<String, String>> = Rules.defaultTimes): Snapshot {
        val table = Table(id = 1, startDate = date.toString())
        return Snapshot(
            listOf(table),
            listOf(TimeTable()),
            table,
            Style(),
            times,
            listOf(
                FullCourse(
                    Course(id = 1, tableId = 1, name = "线性代数", color = "#123456"),
                    listOf(
                        CourseMeeting(
                            courseId = 1,
                            meeting = Meeting(day = 1, startNode = 1, step = 2),
                        )
                    ),
                )
            ),
            emptyMap(),
        )
    }

    private fun output(text: String): JsonObject =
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
        }

    @Test
    fun missingClockDoesNotPreventPlacementOrInventClock() {
        val review = SmartImport.review(source())
        assertEquals(1, review.draft.meetings.size)
        assertEquals("", review.draft.meetings.single().startTime)
        assertFalse(review.draft.meetings.single().ownTime)
        assertTrue(review.pending.isEmpty())
        assertTrue(
            SmartImport.times(SmartSchedule(courses = listOf(source())), 12).all {
                it.first.isEmpty()
            }
        )
    }

    @Test
    fun missingWeekKeepsAllKnownFactsWithoutSchedulingGuess() {
        val row = source(SmartMeeting(3, 5, 6))
        val review = SmartImport.review(row)
        assertTrue(review.draft.meetings.isEmpty())
        assertEquals(3, review.source.meetings.single().day)
        assertTrue(review.pending.single().contains("周次"))
    }

    @Test
    fun optionalTeacherAndRoomOnlyProduceMissingLabels() {
        val review = SmartImport.review(source())
        assertTrue(review.pending.isEmpty())
        assertEquals(listOf("教师", "教室"), review.missing)
    }

    @Test
    fun unnamedAndUnscheduledCourseIsRetained() {
        val review = SmartImport.review(SmartCourse(note = "学校暂未公布"))
        assertEquals("待命名课程", review.draft.name)
        assertEquals("学校暂未公布", review.draft.note)
        assertTrue(review.pending.isNotEmpty())
    }

    @Test
    fun invalidClockIsPreservedForReviewButNotUsedAsReminderTime() {
        val review = SmartImport.review(source(SmartMeeting(1, 1, 2, "1-16", "25:00", "09:00")))
        assertEquals(1, review.draft.meetings.size)
        assertFalse(review.draft.meetings.single().ownTime)
        assertEquals("25:00", review.source.meetings.single().startTime)
        assertTrue(review.missing.any { it.contains("具体时间") })
    }

    @Test
    fun invalidAndValidMeetingsInOneCourseRemainIndependent() {
        val row =
            source()
                .copy(
                    meetings = listOf(SmartMeeting(8, 1, 2, "1-16"), SmartMeeting(2, 3, 4, "2-9"))
                )
        val review = SmartImport.review(row)
        assertEquals(1, review.pending.size)
        assertEquals(2, review.source.meetings.size)
        assertEquals(2, review.draft.meetings.single().day)
    }

    @Test
    fun discontinuousOddAndEvenWeeksAreExplicit() {
        val m =
            SmartImport.review(source(SmartMeeting(1, 1, 2, "2-8双,11,15"))).draft.meetings.single()
        assertEquals(setOf(2, 4, 6, 8, 11, 15), Rules.parseWeeks(m.weeks))
    }

    @Test
    fun conflictsRespectOddAndEvenWeeks() {
        val schedule =
            SmartSchedule(
                courses =
                    listOf(
                        source(SmartMeeting(1, 1, 2, "1-16单")),
                        source(SmartMeeting(1, 1, 2, "1-16双")),
                    )
            )
        assertEquals(0, SmartImport.conflicts(schedule))
        assertEquals(1, SmartImport.conflicts(schedule.copy(courses = listOf(source(), source()))))
    }

    @Test
    fun onlyExplicitMondayIsRecognized() {
        assertNull(SmartImport.monday(SmartSchedule(firstMonday = "2026-12-01")))
        assertNull(SmartImport.monday(SmartSchedule()))
        assertEquals(date, SmartImport.monday(SmartSchedule(firstMonday = date.toString())))
    }

    @Test
    fun nullableModelCollectionsAreHandledAndUntrustedStyleIgnored() {
        val result =
            SmartImport.read(
                """{"courses":[{"name":"测试","meetings":null}],"periods":null,"style":{"itemHeight":99999}}"""
            )
        assertTrue(result.courses.single().meetings.isEmpty())
        assertTrue(result.periods.isEmpty())
        assertNull(result.style)
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedNameIsRejected() {
        SmartImport.read(
            Gson().toJson(SmartSchedule(courses = listOf(source().copy(name = "课".repeat(201)))))
        )
    }

    @Test
    fun archiveRoundTripKeepsIncompleteFactsAndAppearance() {
        val original =
            SmartSchedule(
                name = "保留",
                nodes = 20,
                style = Style(itemHeight = 70),
                firstMonday = date.toString(),
                courses = listOf(source(SmartMeeting(3, null, null, null, "14:00", null))),
                periods = listOf(SmartPeriod(1, "08:15", null)),
            )
        val restored = SmartArchive.read(SmartArchive.write(original))!!
        assertEquals(original, restored)
        assertNull(SmartArchive.read(Transfer.backup(ParsedSchedule())))
    }

    @Test
    fun htmlRetainsCellGeometryAndRemovesLoginAndScriptContent() {
        val text =
            SmartSourceText.clean(
                """<html><form><input value="secret">password</form><script>evil()</script>
            <table><tr><th>星期一</th></tr><tr><td rowspan="2">数学<br>周次：2-17</td></tr></table></html>"""
            )
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("evil"))
        assertFalse(text.contains("password"))
        val root = JsonParser.parseString(text).asJsonObject
        val cell =
            root["tables"]
                .asJsonArray[0]
                .asJsonArray[1]
                .asJsonObject["cells"]
                .asJsonArray[0]
                .asJsonObject
        assertEquals(2, cell["rowSpan"].asInt)
        assertTrue(cell["text"].asString.contains("2-17"))
    }

    @Test
    fun identifiersAreRemovedWithoutDeletingWholeTableJson() {
        val safe = SmartSourceText.clean("""{"tables":[{"text":"学号：3026106001；数学 1-16周"}]}""")
        assertTrue(safe.contains("数学"))
        assertFalse(safe.contains("3026106001"))
    }

    @Test
    fun freeSlotsMergeBusyPeriodsWithoutWrappingMidnight() {
        val slots =
            TimetableTools.freeSlots(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                60,
                listOf(
                    LocalTime.of(9, 0) to LocalTime.of(11, 0),
                    LocalTime.of(10, 0) to LocalTime.of(12, 0),
                ),
            )
        assertEquals(
            listOf(
                LocalTime.of(8, 0) to LocalTime.of(9, 0),
                LocalTime.of(12, 0) to LocalTime.of(18, 0),
            ),
            slots,
        )
    }

    @Test
    fun missingClockMakesFreeTimeUnknown() {
        val tools = TimetableTools(snapshot(List(20) { "" to "" }), date)
        val result =
            tools
                .execute(
                    "find_free_slots",
                    JsonParser.parseString("""{"date":"2026-11-30","minutes":60}""").asJsonObject,
                )
                .json
        assertEquals(0, result["slots"].asJsonArray.size())
        assertTrue(result["warning"].asString.isNotBlank())
    }

    @Test
    fun unconfirmedTermDoesNotReportDatedCourses() {
        val data = snapshot().copy(importBatches = listOf(ImportBatch("test", 1, 1, false, "", 0)))
        assertEquals(0, TimetableTools(data, date).day(date)["courses"].asJsonArray.size())
    }

    @Test
    fun eventToolProducesOnlyValidatedDraft() {
        val result =
            TimetableTools(snapshot(), date)
                .execute(
                    "draft_event",
                    JsonParser.parseString(
                            """{"title":"组会","date":"2026-12-02","start":"19:00","end":"20:00","remindMinutes":30}"""
                        )
                        .asJsonObject,
                )
        assertEquals("draft_only", result.json["status"].asString)
        assertEquals(30, result.agenda!!.alarmAdvanceMinutes)
        assertTrue(result.agenda!!.alarmEnabled)
    }

    @Test(expected = IllegalArgumentException::class)
    fun unknownAgentToolIsRejected() {
        TimetableTools(snapshot(), date).execute("delete_all", JsonObject())
    }

    @Test
    fun importClientSendsImageAndParsesCompletedResult() = runBlocking {
        var usage = AiUsage()
        val client =
            DeepSeekClient(
                AiTransport { body ->
                    assertTrue(body.toString().contains("input_image"))
                    output("""{"courses":[{"name":"数学","meetings":[]}]}""").apply {
                        add(
                            "usage",
                            JsonParser.parseString("""{"input_tokens":12,"output_tokens":8}"""),
                        )
                    }
                }
            ) {
                usage = it
            }
        assertEquals("数学", client.import("课表", "data:image/jpeg;base64,AA==").courses.single().name)
        assertEquals(AiUsage(12, 8), usage)
    }

    @Test
    fun incompleteResponseNeverBecomesImportData() = runBlocking {
        val client =
            DeepSeekClient(
                AiTransport { JsonObject().apply { addProperty("status", "incomplete") } }
            )
        assertTrue(runCatching { client.import("数学") }.isFailure)
    }

    @Test
    fun agentExecutesReadToolAndReturnsGroundedResponse() = runBlocking {
        var calls = 0
        val client =
            DeepSeekClient(
                AiTransport { body ->
                    if (calls++ == 0)
                        JsonParser.parseString(
                                """{"status":"completed","output":[{"type":"function_call","name":"read_schedule","call_id":"read1","arguments":"{\"date\":\"2026-11-30\",\"days\":1}"}]}"""
                            )
                            .asJsonObject
                    else {
                        assertTrue(body.toString().contains("function_call_output"))
                        assertTrue(body.toString().contains("线性代数"))
                        output("今天第一、二节有线性代数。")
                    }
                }
            )
        assertTrue(TimetableAgent(client).ask("今天的课", snapshot(), date).text.contains("线性代数"))
        assertEquals(2, calls)
    }

    @Test
    fun agentLoopIsBoundedEvenWhenModelKeepsRequestingTools() = runBlocking {
        var calls = 0
        val client =
            DeepSeekClient(
                AiTransport {
                    calls++
                    JsonParser.parseString(
                            """{"status":"completed","output":[{"type":"function_call","name":"read_schedule","call_id":"read1","arguments":"{\"date\":\"2026-11-30\",\"days\":1}"}]}"""
                        )
                        .asJsonObject
                }
            )
        assertTrue(runCatching { TimetableAgent(client).ask("今天", snapshot(), date) }.isFailure)
        assertEquals(3, calls)
    }
}
