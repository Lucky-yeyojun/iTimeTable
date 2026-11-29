package com.itimetable.lab.domain

import java.time.LocalDate

object WidgetRules {
    fun dayCell(firstOfMonth:LocalDate,day:Int):Int {
        require(day in 1..firstOfMonth.lengthOfMonth())
        return firstOfMonth.withDayOfMonth(1).dayOfWeek.value-1+day-1
    }
    fun showFooter(width:Int,height:Int)=width>=280 && height>=320
}
