package com.itimetable.lab.integration

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.*
import android.net.Uri
import android.widget.RemoteViews
import com.itimetable.lab.R
import com.itimetable.lab.data.Snapshot
import com.itimetable.lab.domain.*
import java.time.LocalDate

object AgendaDayWidgets {
    fun update(context: Context, data: Snapshot, id: Int, today: LocalDate) {
        val manager = AppWidgetManager.getInstance(context)
        val date = AgendaDayLayout.selectedDate(data.settings, id, today)
        val plan = AgendaDayLayout.plan(data, date)
        val showDone = AgendaDayLayout.showCompleted(data.settings)
        val dark = data.settings["widget.$id.dark"] == "true"
        val views = RemoteViews(context.packageName, R.layout.widget_agenda_day)
        val width = WeekWidgetAppearance.width(context, manager.getAppWidgetOptions(id))
        views.setTextViewTextSize(
            R.id.widget_title,
            android.util.TypedValue.COMPLEX_UNIT_SP,
            if (width < 260) 17f else 20f,
        )
        val ink = if (dark) android.graphics.Color.WHITE else 0xff242832.toInt()
        val secondary = if (dark) 0xffa9afbd.toInt() else 0xff848995.toInt()
        views.setInt(
            R.id.widget_root,
            "setBackgroundResource",
            if (dark) R.drawable.widget_surface_dark else R.drawable.widget_surface,
        )
        views.setTextViewText(
            R.id.widget_title,
            "${date.monthValue}月${date.dayOfMonth}日 周${Rules.dayNames[date.dayOfWeek.value - 1]}",
        )
        views.setTextViewText(
            R.id.widget_subtitle,
            "待办 ${plan.pending.size} 项" +
                if (showDone && plan.completed.isNotEmpty()) " · 已完成 ${plan.completed.size} 项"
                else "",
        )
        views.setTextColor(R.id.widget_title, ink)
        views.setTextColor(R.id.widget_subtitle, secondary)
        views.setTextColor(R.id.widget_day_today, ink)
        views.setTextViewText(R.id.widget_day_today, if (date == today) "今天" else "返回今天")
        views.setTextViewText(R.id.widget_empty, "暂无待办日程")
        views.setTextColor(R.id.widget_empty, secondary)
        views.setImageViewResource(
            R.id.widget_add_icon,
            if (dark) R.drawable.widget_add_light else R.drawable.ic_outline_add_24,
        )
        views.setInt(R.id.widget_day_previous, "setColorFilter", ink)
        views.setInt(R.id.widget_day_next, "setColorFilter", ink)
        listOf(
                R.id.widget_day_previous to -1,
                R.id.widget_day_next to 1,
                R.id.widget_day_today to 0,
            )
            .forEach { (view, delta) ->
                views.setOnClickPendingIntent(
                    view,
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(context, WidgetActionReceiver::class.java)
                            .setData(Uri.parse("itimetable://day/$id/move/$delta"))
                            .putExtra("widgetId", id)
                            .putExtra("dayDelta", delta),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
        views.setOnClickPendingIntent(
            R.id.widget_add,
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, com.itimetable.lab.ui.QuickAgendaActivity::class.java)
                    .setData(Uri.parse("itimetable://day/$id/add/$date"))
                    .putExtra("agendaDate", date.toString())
                    .putExtra("widgetId", id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        val collapsed = data.settings["widget.$id.completedCollapsed"] == "true"
        val service =
            Intent(context, CourseWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra("widgetDate", date.toString())
                .setData(Uri.parse("itimetable://day/$id/$date/$showDone/$collapsed/$dark"))
        views.setRemoteAdapter(R.id.widget_list, service)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        views.setPendingIntentTemplate(
            R.id.widget_list,
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, WidgetActionReceiver::class.java)
                    .setData(Uri.parse("itimetable://day/$id/row")),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            ),
        )
        manager.updateAppWidget(id, views)
        manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
    }
}
