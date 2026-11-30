package com.itimetable.lab.integration

import com.itimetable.lab.R

data class WidgetChoice(
    val label: String,
    val provider: Class<*>,
    val preview: Int,
    val agenda: Boolean,
)

object WidgetCatalog {
    val choices =
        listOf(
            WidgetChoice("今日课表", TodayWidget::class.java, R.drawable.preview_course_day, false),
            WidgetChoice("本周课表", WeekWidget::class.java, R.drawable.preview_course_week, false),
            WidgetChoice("今日日程", AgendaDayWidget::class.java, R.drawable.preview_agenda_day, true),
            WidgetChoice(
                "本周日程",
                AgendaWeekWidget::class.java,
                R.drawable.preview_agenda_week_grid,
                true,
            ),
        )

    fun forProvider(name: String?) =
        choices.firstOrNull { it.provider.simpleName == name?.substringAfterLast('.') }
            ?: choices.first()
}
