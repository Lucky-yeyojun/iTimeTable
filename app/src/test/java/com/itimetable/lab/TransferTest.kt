package com.itimetable.lab

import com.itimetable.lab.domain.*
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class TransferTest {
    @Test
    fun importsBackupActuallyExportedByOriginal() {
        val text =
            javaClass
                .getResourceAsStream("/original-export.itimetable_schedule")!!
                .bufferedReader()
                .use { it.readText() }
        val data = Transfer.readBackup(text)
        assertEquals("兼容验收课表", data.name)
        assertEquals(4, data.courses.size)
        assertEquals(5, data.courses.sumOf { it.meetings.size })
        assertEquals("2026-09-07", data.startDate)
        assertEquals(12, data.nodes)
        assertEquals("分享_实验作息", data.timeName)
    }

    @Test
    fun timeConfigurationSurvivesBackup() {
        val data =
            sample()
                .copy(
                    timeName = "夏季作息",
                    sameLen = true,
                    courseLen = 45,
                    sameBreakLen = true,
                    breakLen = 15,
                )
        val restored = Transfer.readBackup(Transfer.backup(data))
        assertEquals("夏季作息", restored.timeName)
        assertTrue(restored.sameLen)
        assertTrue(restored.sameBreakLen)
        assertEquals(45, restored.courseLen)
        assertEquals(15, restored.breakLen)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyBackupStillValidatesTableRange() {
        Transfer.readBackup(Transfer.backup(ParsedSchedule(nodes = 0, maxWeek = 0)))
    }

    @Test
    fun backupUsesOriginalBooleanWireType() {
        val data = Transfer.backup(sample()).lines()[4]
        val field =
            com.google.gson.JsonParser.parseString(data)
                .asJsonArray[0]
                .asJsonObject
                .get("ownTime")
                .asJsonPrimitive
        assertTrue(field.isBoolean)
    }

    private fun sample() =
        ParsedSchedule(
            name = "2026 秋季",
            startDate = "2026-09-07",
            courses =
                listOf(
                    CourseDraft(
                        "数学,分析",
                        note = "第一行\n第二行\"引号\"",
                        credit = 3.5,
                        meetings =
                            mutableListOf(
                                Meeting(weeks = "1,3,5", teacher = "张老师", room = "A;101"),
                                Meeting(
                                    day = 4,
                                    startNode = 3,
                                    step = 3,
                                    type = 2,
                                    ownTime = true,
                                    startTime = "10:00",
                                    endTime = "12:30",
                                ),
                            ),
                    )
                ),
        )

    @Test
    fun backupRoundTripRetainsDetails() {
        val original = sample()
        val raw = Transfer.backup(original)
        assertEquals(5, raw.lines().size)
        val restored = Transfer.readBackup(raw)
        assertEquals(original.name, restored.name)
        assertEquals(original.courses[0].note, restored.courses[0].note)
        assertEquals(3.5, restored.courses[0].credit, 0.0)
        assertEquals(4, restored.courses[0].meetings.size)
        assertEquals(listOf(1, 3, 5), restored.courses[0].meetings.take(3).map { it.startWeek })
        assertEquals("12:30", restored.courses[0].meetings.last().endTime)
    }

    @Test
    fun csvRoundTripSupportsUnicodeAndQuoting() {
        val restored = Transfer.readCsv(Transfer.csv(sample()))
        assertEquals("数学,分析", restored.courses.first().name)
        assertEquals("张老师", restored.courses.first().meetings.first().teacher)
        assertEquals("1,3,5", restored.courses.first().meetings.first().weeks)
    }

    @Test
    fun semicolonDelimitedCsv() {
        val p = Transfer.readCsv("课程名称;星期;开始节数;结束节数;老师;地点;周数\n物理;星期三;3;4;李;B201;1-16双")
        assertEquals(3, p.courses[0].meetings[0].day)
        assertEquals((2..16 step 2).toSet(), Rules.parseWeeks(p.courses[0].meetings[0].weeks))
    }

    @Test
    fun quotedNewlineAndEscapedQuotes() {
        val rows = Transfer.csvRows("a,b\r\n\"x\n\"\"y\"\"\",z\r\n")
        assertEquals("x\n\"y\"", rows[1][0])
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedCsvRejected() {
        Transfer.readCsv("课程名称,星期,开始节数,结束节数,老师,地点,周数\n错误课程,1,4,2,无,无,1-16")
    }

    @Test(expected = IllegalArgumentException::class)
    fun unmatchedQuoteRejected() {
        Transfer.csvRows("a,b\n\"open,b")
    }

    @Test
    fun htmlTabularImport() {
        val p =
            Transfer.readHtml(
                "<table><tr><th>课程名称</th><th>星期</th><th>开始节数</th><th>结束节数</th><th>老师</th><th>地点</th><th>周数</th></tr><tr><td>化学</td><td>2</td><td>1</td><td>2</td><td>王</td><td>实验室</td><td>1-8</td></tr></table>"
            )
        assertEquals("化学", p.courses[0].name)
        assertEquals(2, p.courses[0].meetings[0].day)
    }

    @Test
    fun calendarUsesTimezoneEscapingAndOnlyActiveWeeks() {
        val p =
            sample()
                .copy(
                    courses =
                        listOf(
                            sample()
                                .courses[0]
                                .copy(
                                    meetings =
                                        mutableListOf(
                                            Meeting(
                                                startWeek = 1,
                                                endWeek = 3,
                                                type = 1,
                                                teacher = "甲",
                                                room = "A;101",
                                            )
                                        )
                                )
                        )
                )
        val ics = Transfer.ical(p, ZoneId.of("Asia/Shanghai"))
        assertEquals(2, Regex("BEGIN:VEVENT").findAll(ics).count())
        assertTrue(ics.contains("DTSTART:20260907T000000Z"))
        assertTrue(ics.contains("SUMMARY:数学\\,分析"))
        assertTrue(ics.contains("LOCATION:A\\;101"))
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
    }

    @Test
    fun calendarFoldsLongUnicodeLines() {
        val p =
            sample()
                .copy(
                    courses =
                        listOf(
                            CourseDraft(
                                "长课程名称".repeat(20),
                                meetings = mutableListOf(Meeting(endWeek = 1)),
                            )
                        )
                )
        val ics = Transfer.ical(p)
        assertTrue(ics.lines().all { it.toByteArray(Charsets.UTF_8).size <= 75 })
    }
}
