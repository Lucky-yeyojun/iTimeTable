package com.itimetable.lab.integration

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.*
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import com.itimetable.lab.R
import com.itimetable.lab.data.Snapshot

/** The app and Android 15 picker use the same renderer as the real weekly widget. */
object WeekWidgetPreviews {
    private var lastKey: Int? = null
    private var retryAt = 0L
    private var lastAgendaKey: Int? = null
    private var agendaRetryAt = 0L

    @Synchronized
    fun publish(context: Context, data: Snapshot) {
        if (Build.VERSION.SDK_INT < 35) return
        val agendaKey =
            listOf(
                    data.agendaEvents,
                    data.agendaTags,
                    data.agendaCompletions,
                    data.settings["theme"],
                    java.time.LocalDate.now(),
                )
                .hashCode()
        if (lastAgendaKey != agendaKey && SystemClock.elapsedRealtime() >= agendaRetryAt) {
            val preview = RemoteViews(context.packageName, R.layout.preview_agenda_week)
            preview.setImageViewBitmap(
                R.id.widget_preview_image,
                AgendaWeekWidgets.preview(data, width = 260),
            )
            val accepted =
                runCatching {
                        AppWidgetManager.getInstance(context)
                            .setWidgetPreview(
                                ComponentName(context, AgendaWeekWidget::class.java),
                                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                                preview,
                            )
                    }
                    .getOrDefault(false)
            if (accepted) lastAgendaKey = agendaKey
            else agendaRetryAt = SystemClock.elapsedRealtime() + 30 * 60 * 1000
        }
        val key =
            listOf(data.table, data.style, data.times, data.courses, java.time.LocalDate.now())
                .hashCode()
        if (lastKey == key || SystemClock.elapsedRealtime() < retryAt) return
        val views = RemoteViews(context.packageName, R.layout.preview_course_week)
        views.setImageViewBitmap(
            R.id.widget_preview_image,
            Widgets.render(data, 0, hostWidth = 260),
        )
        val accepted =
            runCatching {
                    AppWidgetManager.getInstance(context)
                        .setWidgetPreview(
                            ComponentName(context, WeekWidget::class.java),
                            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                            views,
                        )
                }
                .getOrDefault(false)
        if (accepted) lastKey = key else retryAt = SystemClock.elapsedRealtime() + 30 * 60 * 1000
    }
}
