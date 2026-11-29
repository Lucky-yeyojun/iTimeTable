package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class WeekGridTransferTest {
    @Test
    fun blockElementsSeparateCourseNameFromMetadata() {
        for (meta in
            listOf("<div>周次：1-16</div><div>节次：1-2</div>", "<div>节次：1-2</div><div>周次：1-16</div>")) {
            val course = Transfer.readHtml(grid("<div>概率论（选修）</div>" + meta)).courses.single()
            assertEquals("概率论（选修）", course.name)
            assertEquals(2, course.meetings.single().step)
            assertEquals(16, course.meetings.single().endWeek)
        }
    }

    private fun grid(first: String, second: String = "", span: Int = 1) =
        """<table><tr><th colspan="2">时间</th>${(1..7).joinToString(""){"<th>星期${Rules.dayNames[it-1]}</th>"}}</tr><tr><td rowspan="2">上午</td><td>第1节</td><td rowspan="$span">$first</td><td>$second</td>${"<td></td>".repeat(5)}</tr><tr><td>第2节</td>${"<td></td>".repeat(if(span==2)6 else 7)}</tr></table>"""

    @Test
    fun taggedMetadataAndParenthesizedWeeksArePreserved() {
        val html =
            grid(
                """<div class="kbcontent">高等数学（实验）<br><font title="老师">陈老师</font><br><font title="周次(节次)">1-16(周)[01-02节]</font><br><font title="教室">A101</font></div>""",
                span = 2,
            )
        val course = Transfer.readHtml(html).courses.single()
        val m = course.meetings.single()
        assertEquals("高等数学（实验）", course.name)
        assertEquals("陈老师", m.teacher)
        assertEquals("A101", m.room)
        assertEquals(1, m.day)
        assertEquals(1, m.startNode)
        assertEquals(2, m.step)
        assertEquals(16, m.endWeek)
    }

    @Test
    fun oddWeeksInsideParenthesesAreRecognized() {
        val meeting =
            Transfer.readHtml(grid("大学英语<br>李老师<br>1-16(单周)[03-04节]"))
                .courses
                .single()
                .meetings
                .single()
        assertEquals(1, meeting.type)
        assertEquals(3, meeting.startNode)
        assertEquals(2, meeting.step)
        assertFalse(Rules.active(meeting, 2))
        assertTrue(Rules.active(meeting, 15))
    }

    @Test
    fun separatorRetainsBothCoursesInSameCell() {
        val p = Transfer.readHtml(grid("数学<br>1-8周 第1-2节<hr>物理<br>9-16周 第1-2节"))
        assertEquals(listOf("数学", "物理"), p.courses.map { it.name })
        assertEquals(9, p.courses[1].meetings.single().startWeek)
    }

    @Test
    fun disjointPeriodsDoNotBecomeOneLongCourse() {
        val meetings = Transfer.readHtml(grid("实验课<br>1-8周 第1,3节")).courses.single().meetings
        assertEquals(listOf(1, 3), meetings.map { it.startNode })
        assertEquals(listOf(1, 1), meetings.map { it.step })
    }

    @Test
    fun unknownNonemptyCellProducesVisibleWarning() {
        val parsed = Transfer.readHtml(grid("数学<br>1-8周 第1节", "未标周次的课程"))
        assertEquals(1, parsed.courses.size)
        assertTrue(parsed.warnings.single().contains("未识别"))
    }

    @Test
    fun rowspanCoversMultiplePhysicalPeriodsWithoutShiftingWeekday() {
        val parsed = Transfer.readHtml(grid("数学<br>1-8周", span = 2))
        val m = parsed.courses.single().meetings.single()
        assertEquals(1, m.day)
        assertEquals(1, m.startNode)
        assertEquals(2, m.step)
    }
}
