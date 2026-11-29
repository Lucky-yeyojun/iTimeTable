package com.itimetable.lab
import com.itimetable.lab.domain.*
import com.itimetable.lab.data.*
import org.junit.Assert.*
import org.junit.Test
class AgendaProjectionTest {
 private fun data(merge:Boolean,allDay:Boolean=false):Snapshot {
  val table=Table(id=1,name="示例",startDate="2026-11-23")
  return Snapshot(listOf(table),emptyList(),table,Style(),listOf("08:00" to "08:50","09:00" to "09:50"),emptyList(),mapOf("mergeAgendaCourses" to merge.toString()),listOf(AgendaEvent(id=7,details=AgendaDraft(title="讨论",startDate="2026-11-23",endDate="2026-11-23",startTime="08:30",endTime="09:30",allDay=allDay))))
 }
 @Test fun mergeIsOffByDefault(){assertTrue(AgendaProjection.courses(data(false),1).isEmpty())}
 @Test fun mergingIsPresentationOnlyAndSpansIntersectingPeriods(){val d=data(true);val c=AgendaProjection.courses(d,1).single();assertEquals(-7L,c.course.id);assertEquals(2,c.sessions.single().meeting.step);assertTrue(d.courses.isEmpty());assertEquals(1,d.agendaEvents.size)}
 @Test fun eventAppearsOnlyInItsActualWeek(){assertTrue(AgendaProjection.courses(data(true),2).isEmpty());assertEquals(2,AgendaProjection.courses(data(true,true),1).single().sessions.single().meeting.step)}
}
