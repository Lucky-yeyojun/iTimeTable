package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class AcademicPageImportTest {
    @Test
    fun scriptActivitiesKeepWeekMasksAndSeparateDaysAndPeriods() {
        val parsed =
            Transfer.readHtml(
                """<script>
            activity = new TaskActivity("t1","陈老师","c1","线性代数","r1","A101","101010");
            index = 0*unitCount+0; index = 0*unitCount+1; index = 3*unitCount+4;
        </script>"""
            )
        val course = parsed.courses.single()
        assertEquals("线性代数", course.name)
        assertEquals(listOf(1, 4), course.meetings.map { it.day })
        assertEquals(listOf(1, 5), course.meetings.map { it.startNode })
        assertEquals(listOf(2, 1), course.meetings.map { it.step })
        assertTrue(course.meetings.all { it.teacher == "陈老师" && it.room == "A101" })
        assertEquals(setOf(1, 3, 5), Rules.parseWeeks(course.meetings.first().weeks))
    }

    @Test
    fun scriptSemesterOffsetIsAppliedBeforeSavingWeeks() {
        val p =
            Transfer.readHtml(
                """<script>table.marshalTable(2,1,4);activity = new TaskActivity("t","教师","c","实验","r","实验室","01101");index = 2*unitCount+2;</script>"""
            )
        assertEquals(setOf(1, 2, 4), Rules.parseWeeks(p.courses.single().meetings.single().weeks))
    }

    @Test
    fun studentActivityArraysKeepWeekIndexesCreditsAndNotes() {
        val p =
            StructuredTransfer.read(
                """{"studentTableVms":[{"activities":[{"courseName":"程序设计","weekday":2,"startUnit":3,"endUnit":4,"weekIndexes":[1,3,5],"teachers":["陈","王"],"room":"B201","credits":2.5,"lessonRemark":"分组实验"}]}]}"""
            )
        val c = p.courses.single()
        assertEquals(2.5, c.credit, 0.0)
        assertEquals("分组实验", c.note)
        assertEquals("陈,王", c.meetings.single().teacher)
        assertEquals(setOf(1, 3, 5), Rules.parseWeeks(c.meetings.single().weeks))
    }

    @Test
    fun attributedCellsDoNotRequireAVisibleWeekdayHeader() {
        val p =
            Transfer.readHtml(
                """<table><tr><td xq="2" jc="3" rowspan="2"><div>经济学<br>王老师<br>1-16周<br>教室：A102</div></td></tr></table>"""
            )
        val m = p.courses.single().meetings.single()
        assertEquals("经济学", p.courses.single().name)
        assertEquals(2, m.day)
        assertEquals(3, m.startNode)
        assertEquals(2, m.step)
        assertEquals("A102", m.room)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidScriptMaskRejectsTheImport() {
        Transfer.readHtml(
            """<script>activity = new TaskActivity("t","教师","c","数学","r","A101","not-weeks");index = 0*unitCount+0;</script>"""
        )
    }
}
