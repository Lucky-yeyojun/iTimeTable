package com.itimetable.lab.integration

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import com.itimetable.lab.data.Snapshot

object WeekWidgetAppearance {
    const val MIN_WIDTH_DP = 180
    const val MIN_HEIGHT_DP = 180

    fun dark(context: Context, data: Snapshot) =
        when (data.settings["theme"]) {
            "深色" -> true
            "浅色" -> false
            else ->
                context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
        }

    // Some desktop hosts report orientation ranges in their own display profile.
    // Their RemoteViews size chooser uses a different density; use the current
    // orientation's range instead of offering mismatched bitmap variants.
    fun usesDisplayProfile(options: Bundle) = options.containsKey("display_profile")

    fun width(context: Context, options: Bundle): Int {
        val landscape =
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return options
            .getInt(
                if (usesDisplayProfile(options) && landscape)
                    AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
                else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
                320,
            )
            .coerceAtLeast(120)
    }

    fun height(context: Context, options: Bundle): Int {
        val landscape =
            context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return options
            .getInt(
                if (usesDisplayProfile(options) && !landscape)
                    AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT
                else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
                300,
            )
            .coerceAtLeast(100)
    }

    fun bodyHeight(height: Int) = (height - 104 - if (height >= 260) 28 else 0).coerceAtLeast(28)
}
