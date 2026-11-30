package com.itimetable.lab.integration

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.*
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.itimetable.lab.R
import com.itimetable.lab.data.Snapshot
import com.itimetable.lab.domain.Rules
import java.time.LocalDate

object AgendaWeekWidgets {
    val dayViews =
        listOf(
            R.id.agenda_week_day_0,
            R.id.agenda_week_day_1,
            R.id.agenda_week_day_2,
            R.id.agenda_week_day_3,
            R.id.agenda_week_day_4,
            R.id.agenda_week_day_5,
            R.id.agenda_week_day_6,
        )

    fun preview(
        data: Snapshot,
        width: Int = 320,
        height: Int = 300,
        date: LocalDate = LocalDate.now(),
    ) =
        AgendaWeekRenderer(
                data,
                Rules.monday(date),
                data.settings["theme"] == "深色",
                width,
                height,
                date,
            )
            .preview()

    fun update(context: Context, data: Snapshot, id: Int, today: LocalDate) {
        val manager = AppWidgetManager.getInstance(context)
        val options = manager.getAppWidgetOptions(id)
        val width = WeekWidgetAppearance.width(context, options)
        val height = WeekWidgetAppearance.height(context, options)
        val offset =
            (data.settings["widget.$id.weekOffset"]?.toIntOrNull() ?: 0).coerceIn(-520, 520)
        val monday = Rules.monday(today).plusWeeks(offset.toLong())
        val dark = data.settings["widget.$id.dark"] == "true"
        val renderer =
            AgendaWeekRenderer(
                data,
                monday,
                dark,
                width - 16,
                WeekWidgetAppearance.bodyHeight(height),
                today,
            )
        val views = RemoteViews(context.packageName, R.layout.widget_week)
        val ink = if (dark) android.graphics.Color.WHITE else 0xff242832.toInt()
        views.setInt(
            R.id.widget_root,
            "setBackgroundResource",
            if (dark) R.drawable.widget_surface_dark else R.drawable.widget_surface,
        )
        views.setTextViewText(
            R.id.widget_title,
            if (offset == 0) "本周日程" else "${monday.monthValue}月${monday.dayOfMonth}日起",
        )
        views.setTextColor(R.id.widget_title, ink)
        views.setTextViewText(
            R.id.widget_subtitle,
            "${monday.monthValue}/${monday.dayOfMonth} — ${monday.plusDays(6).monthValue}/${monday.plusDays(6).dayOfMonth} · 按时间查看",
        )
        views.setTextColor(
            R.id.widget_subtitle,
            if (dark) 0xffa9afbd.toInt() else 0xff848995.toInt(),
        )
        views.setTextViewText(R.id.widget_week_label, "${if(offset==0)"本周" else "返回本周"} · 日程")
        views.setViewVisibility(R.id.widget_week_navigation, View.VISIBLE)
        views.setViewVisibility(R.id.widget_week_header, View.VISIBLE)
        views.setImageViewBitmap(R.id.widget_week_header, renderer.header())
        views.setContentDescription(R.id.widget_week_header, "日程星期与日期")
        views.setViewVisibility(R.id.widget_footer, View.GONE)
        views.setViewVisibility(R.id.widget_list, View.VISIBLE)
        views.setViewVisibility(R.id.widget_empty, View.GONE)
        views.setImageViewResource(
            R.id.widget_add_icon,
            if (dark) R.drawable.widget_add_light else R.drawable.ic_outline_add_24,
        )
        views.setOnClickPendingIntent(
            R.id.widget_add,
            PendingIntent.getActivity(
                context,
                id + 900000,
                Intent(context, com.itimetable.lab.ui.MainActivity::class.java)
                    .setAction("add_schedule")
                    .setData(Uri.parse("itimetable://agenda/$id/add"))
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        listOf(R.id.widget_previous to -1, R.id.widget_next_week to 1, R.id.widget_week_label to 0)
            .forEach { (view, delta) ->
                views.setOnClickPendingIntent(
                    view,
                    PendingIntent.getBroadcast(
                        context,
                        id * 10 + delta,
                        Intent(context, WidgetActionReceiver::class.java)
                            .setData(Uri.parse("itimetable://agenda/$id/week/$delta"))
                            .putExtra("widgetId", id)
                            .putExtra("weekDelta", delta),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
        val service =
            Intent(context, CourseWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra("widgetDate", today.toString())
                .putExtra("weekWidth", width - 16)
                .putExtra("weekHeight", WeekWidgetAppearance.bodyHeight(height))
                .setData(Uri.parse("itimetable://agenda/$id/$monday/${width}x$height/$dark/$today"))
        views.setRemoteAdapter(R.id.widget_list, service)
        views.setPendingIntentTemplate(
            R.id.widget_list,
            PendingIntent.getBroadcast(
                context,
                id + 800000,
                Intent(context, WidgetActionReceiver::class.java)
                    .setData(Uri.parse("itimetable://agenda/$id/open")),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            ),
        )
        manager.updateAppWidget(id, views)
        manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
    }
}
