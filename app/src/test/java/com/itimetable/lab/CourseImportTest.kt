package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class CourseImportTest {
    @Test
    fun spreadsheetFormattedWeeksAndEmptyMetadataRemainCompatible() {
        val parsed = Transfer.readCsv("课程名称,星期,开始节数,结束节数,老师,地点,周数\n数学,1,1,2,无,无,1月16日")
        val meeting = parsed.courses.single().meetings.single()
        assertEquals((1..16).toSet(), Rules.parseWeeks(meeting.weeks))
        assertEquals("", meeting.teacher)
        assertEquals("", meeting.room)
    }

    @Test
    fun teachingListsAcceptAliasesPreambleAndSeparatePeriods() {
        val p =
            Transfer.readCsv("2026 秋季课程表\n课程名,星期几,节次,周次,任课教师,教学地点\n数学,周三,\"1-2,5\",1-16单,陈老师,A101")
        val c = p.courses.single()
        assertEquals(listOf(1, 5), c.meetings.map { it.startNode })
        assertEquals(listOf(2, 1), c.meetings.map { it.step })
        assertTrue(c.meetings.all { it.day == 3 && it.teacher == "陈老师" && it.room == "A101" })
        assertFalse(Rules.active(c.meetings.first(), 2))
    }

    @Test
    fun urpSectionsAndTeacherNamesAreNormalized() {
        val p =
            StructuredTransfer.read(
                """{"data":[{"courseName":"物理","dayOfWeek":"MONDAY","beginSection":3,"continuingSection":2,"weekDescription":"1-8,10-16","classroomName":"B202","teacherName":"李老师"}]}"""
            )
        val m = p.courses.single().meetings.single()
        assertEquals(1, m.day)
        assertEquals(3, m.startNode)
        assertEquals(2, m.step)
        assertEquals("B202", m.room)
        assertEquals("李老师", m.teacher)
        assertFalse(Rules.active(m, 9))
    }

    @Test
    fun unitBasedRecordsKeepWeekArraysAndMultipleTeachers() {
        val p =
            StructuredTransfer.read(
                """{"rows":[{"courseName":"实验","weekday":5,"startUnit":7,"endUnit":8,"weekList":[2,4,6],"teachers":[{"name":"甲"},{"name":"乙"}],"roomName":"C301"}]}"""
            )
        val m = p.courses.single().meetings.single()
        assertEquals("甲,乙", m.teacher)
        assertEquals(setOf(2, 4, 6), (1..20).filter { Rules.active(m, it) }.toSet())
    }

    @Test
    fun embeddedCollectionsAndTablesMergeWithoutDuplicatingMeetings() {
        val p =
            Transfer.readHtml(
                """<script>window.kbList=[{"kcmc":"数学]课","xqj":2,"jcs":"1-2","zcd":"1-16"}];const courseList=[{"kcmc":"化学","xqj":4,"jcs":"3-4","zcd":"1-8"}];</script><table><tr><td>课程名称</td><td>星期</td><td>节次</td><td>周数</td></tr><tr><td>数学]课</td><td>2</td><td>1-2</td><td>1-16</td></tr></table>"""
            )
        assertEquals(listOf("数学]课", "化学"), p.courses.map { it.name })
        assertEquals(1, p.courses.first().meetings.size)
    }

    @Test
    fun multipleCourseTablesAndRepeatedHeadersArePreserved() {
        fun table(name: String) =
            "<table><tr><th>课程名称</th><th>星期</th><th>节次</th><th>周数</th></tr><tr><td>$name</td><td>1</td><td>1-2</td><td>1-8</td></tr></table>"
        assertEquals(2, Transfer.readHtml(table("数学") + table("物理")).courses.size)
        assertEquals(1, Transfer.readCsv("课程名,星期,节次,周次\n数学,1,1-2,1-16\n课程名,星期,节次,周次").courses.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedRecognizedRowsCannotBecomePartialImports() {
        Transfer.readHtml(
            """<script type="application/json">[{"kcmc":"数学","xqj":1,"jcs":"1-2","zcd":"1-16"},{"kcmc":"物理","xqj":8,"jcs":"1-2","zcd":"1-16"}]</script>"""
        )
    }

    @Test
    fun pageSnapshotMergesRuntimeRecordsAndReportsInaccessibleFrames() {
        val p =
            CoursePageImport.read(
                """{"pages":[{"html":"<html><p>课表</p></html>","records":[[{"kcmc":"数学","xqj":1,"jcs":"0102","zcd":"1-16"}]]},{"html":"<script>const kbList=[{\"kcmc\":\"数学\",\"xqj\":1,\"jcs\":\"0102\",\"zcd\":\"1-16\"}];</script>","records":[]}],"blockedFrames":1}"""
            )
        assertEquals(1, p.courses.size)
        assertEquals(1, p.courses.single().meetings.size)
        assertEquals(1, p.warnings.size)
    }

    @Test
    fun unrelatedJsonCannotProduceCourses() {
        assertNull(
            StructuredTransfer.tryRead("""{"user":{"name":"示例","weekday":1},"token":"example"}""")
        )
        assertNull(Transfer.tryReadHtml("<html><h1>登录</h1><input type=password></html>"))
    }

    @Test
    fun identicalTitlesKeepDifferentRoomsAndDisjointWeeks() {
        val p =
            StructuredTransfer.read(
                """[{"name":"数学","day":1,"startNode":1,"endNode":2,"weeks":"1-8","room":"A"},{"name":"数学","day":1,"startNode":1,"endNode":2,"weeks":"9-16","room":"B"}]"""
            )
        assertEquals(1, p.courses.size)
        assertEquals(listOf("A", "B"), p.courses.single().meetings.map { it.room })
    }
}
