package com.itimetable.lab.integration

import com.google.gson.Gson
import com.itimetable.lab.domain.Style

object WidgetStyles {
    fun get(settings: Map<String, String>, kind: String): Style =
        runCatching { Gson().fromJson(settings["widgetStyle.$kind"], Style::class.java) }
            .getOrNull()
            ?: Style(
                itemAlpha = 85,
                itemHeight = 32,
                showOtherWeekCourse = false,
                showTime = kind != "week",
                courseTextColor = if (kind == "week") -1 else 0xff202128.toInt(),
            )
}
