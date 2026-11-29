package com.itimetable.lab

import com.itimetable.lab.domain.WidgetRules
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WidgetRulesTest {
 @Test fun calendarStartsMondayAndIncludesSundayStart(){
  assertEquals(6,WidgetRules.dayCell(LocalDate.of(2026,11,1),1))
  assertEquals(35,WidgetRules.dayCell(LocalDate.of(2026,11,1),30))
  assertEquals(0,WidgetRules.dayCell(LocalDate.of(2026,6,1),1))
 }
 @Test fun leapMonthKeepsLastDay(){assertEquals(31,WidgetRules.dayCell(LocalDate.of(2024,2,1),29))}
 @Test fun footerNeedsBothDimensions(){
  assertFalse(WidgetRules.showFooter(150,600));assertFalse(WidgetRules.showFooter(600,180))
  assertTrue(WidgetRules.showFooter(280,320))
 }
}
