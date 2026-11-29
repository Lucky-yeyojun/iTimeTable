package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class StructuredTransferTest {
    @Test
    fun embeddedKingoBitmaskIsNotMistakenForWeekNumber() {
        val parsed =
            Transfer.readHtml(
                """<script>var scheduleList = [{"KCM":"实验]课程","SKJS":"陈老师","SKDD":"","YPSJDD":"A101","SKZC":"10101000","KSJC":3,"JSJC":4,"SKXQ":2}];var notArrangedList=[];</script>"""
            )
        val c = parsed.courses.single()
        val m = c.meetings.single()
        assertEquals("实验]课程", c.name)
        assertEquals("A101", m.room)
        assertEquals(2, m.day)
        assertEquals(3, m.startNode)
        assertEquals(2, m.step)
        assertEquals(setOf(1, 3, 5), (1..20).filter { Rules.active(m, it) }.toSet())
    }

    @Test
    fun nestedApiJsonKeepsDisjointPeriods() {
        val parsed =
            StructuredTransfer.read(
                """{"data":{"rows":[{"kcmc":"数学","xq":4,"jcs":"01020305","zcs":"1-16","rkls":"王老师","jsmc":"B102"}]}}"""
            )
        val meetings = parsed.courses.single().meetings
        assertEquals(listOf(1, 5), meetings.map { it.startNode })
        assertEquals(listOf(3, 1), meetings.map { it.step })
        assertEquals("B102", meetings[0].room)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidRecognizedRowRejectsWholeImport() {
        StructuredTransfer.read(
            """[{"name":"数学","day":1,"startNode":1,"endNode":2,"startWeek":1,"endWeek":16},{"name":"错误","day":8,"startNode":1,"startWeek":1,"endWeek":16}]"""
        )
    }

    @Test
    fun mixedParityRangesRemainIndependent() {
        assertEquals(setOf(1, 3, 6, 8), Rules.parseWeeks("1-4单,6-8双"))
    }
}
