package com.itimetable.lab.integration

import com.google.gson.Gson
import com.itimetable.lab.domain.Style

object WidgetStyles {
    fun get(settings: Map<String, String>, kind: String): Style =
        runCatching {
                Gson()
                    .fromJson(
                        settings["widgetStyle.$kind"]
                            ?: if (kind == "courseDay") settings["widgetStyle.day"] else null,
                        Style::class.java,
                    )
            }
            .getOrNull()
            ?: Style(
                itemAlpha = 85,
                radius = if (kind == "week") 9 else if (kind == "courseDay") 12 else 6,
                itemTextSize = if (kind == "week") 11 else if (kind == "courseDay") 15 else 13,
                hideUntimedRows = kind == "week",
                itemHeight = 32,
                showOtherWeekCourse = false,
                showTime = kind != "week",
                courseTextColor = if (kind == "week") -1 else 0xff202128.toInt(),
            )
}
