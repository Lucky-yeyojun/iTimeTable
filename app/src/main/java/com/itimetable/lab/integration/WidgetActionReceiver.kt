package com.itimetable.lab.integration

import android.content.*
import com.itimetable.lab.LabApplication
import com.itimetable.lab.domain.Rules
import com.itimetable.lab.domain.WeekWidgetLayout
import com.itimetable.lab.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WidgetActionReceiver : BroadcastReceiver() {
    private companion object {
        val dayActions = Mutex()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("dayDelta") || intent.hasExtra("toggleCompleted")) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    dayActions.withLock {
                        val id = intent.getIntExtra("widgetId", -1)
                        val provider =
                            android.appwidget.AppWidgetManager.getInstance(context)
                                .getAppWidgetInfo(id)
                                ?.provider
                                ?.className
                        if (provider != AgendaDayWidget::class.java.name) return@launch
                        val repo = (context.applicationContext as LabApplication).repository
                        val settings = repo.settings()
                        if (intent.hasExtra("dayDelta")) {
                            val today = java.time.LocalDate.now()
                            val selected =
                                com.itimetable.lab.domain.AgendaDayLayout.selectedDate(
                                    settings,
                                    id,
                                    today,
                                )
                            repo.setting(
                                "widget.$id.selectedDate",
                                com.itimetable.lab.domain.AgendaDayLayout.moveDate(
                                    selected,
                                    intent.getIntExtra("dayDelta", 0),
                                    today,
                                ),
                            )
                        } else {
                            repo.setting(
                                "widget.$id.completedCollapsed",
                                (settings["widget.$id.completedCollapsed"] != "true").toString(),
                            )
                        }
                        SystemRefresh.update(context, reminders = false)
                    }
                } finally {
                    pending.finish()
                }
            }
            return
        }
        if (intent.hasExtra("weekDelta")) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val id = intent.getIntExtra("widgetId", -1)
                    val provider =
                        android.appwidget.AppWidgetManager.getInstance(context)
                            .getAppWidgetInfo(id)
                            ?.provider
                            ?.className
                            ?.substringAfterLast('.')
                    if (id >= 0 && provider == "AgendaWeekWidget") {
                        val repo = (context.applicationContext as LabApplication).repository
                        val offset = repo.settings()["widget.$id.weekOffset"]?.toIntOrNull() ?: 0
                        val delta = intent.getIntExtra("weekDelta", 0).coerceIn(-1, 1)
                        repo.setting(
                            "widget.$id.weekOffset",
                            (if (delta == 0) 0 else (offset + delta).coerceIn(-520, 520)).toString(),
                        )
                        SystemRefresh.update(context, reminders = false)
                        return@launch
                    }
                    if (
                        id < 0 ||
                            android.appwidget.AppWidgetManager.getInstance(context)
                                .getAppWidgetInfo(id)
                                ?.provider
                                ?.className
                                ?.substringAfterLast('.') != "WeekWidget"
                    )
                        return@launch
                    val repo = (context.applicationContext as LabApplication).repository
                    val data = repo.snapshot()
                    val table =
                        data.tables.firstOrNull {
                            it.id == data.settings["widget.$id.table"]?.toLongOrNull()
                        } ?: data.table
                    val current = Rules.week(table.startDate).coerceIn(1, table.maxWeek)
                    val delta = intent.getIntExtra("weekDelta", 0).coerceIn(-1, 1)
                    val selected =
                        WeekWidgetLayout.week(
                            current,
                            data.settings["widget.$id.weekOffset"]?.toIntOrNull() ?: 0,
                            table.maxWeek,
                        )
                    val next =
                        if (delta == 0) current else (selected + delta).coerceIn(1, table.maxWeek)
                    repo.setting("widget.$id.weekOffset", (next - current).toString())
                    SystemRefresh.update(context, reminders = false)
                } finally {
                    pending.finish()
                }
            }
            return
        }
        if (intent.hasExtra("agendaDate")) {
            val date =
                runCatching { java.time.LocalDate.parse(intent.getStringExtra("agendaDate")) }
                    .getOrNull() ?: return
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                    .putExtra("agendaEventId", 0L)
                    .putExtra(
                        "agendaStart",
                        date
                            .atStartOfDay(java.time.ZoneId.systemDefault())
                            .toInstant()
                            .toEpochMilli(),
                    )
            )
        } else if (intent.hasExtra("eventId"))
            context.sendBroadcast(
                Intent(context, AgendaCompletionReceiver::class.java)
                    .putExtra("eventId", intent.getLongExtra("eventId", -1))
                    .putExtra("occurrenceDate", intent.getStringExtra("occurrenceDate"))
            )
        else if (intent.hasExtra("agendaOpenId"))
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("agendaEventId", intent.getLongExtra("agendaOpenId", -1))
                    .putExtra("agendaStart", intent.getLongExtra("agendaStart", 0))
            )
        else
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("widgetTable", intent.getLongExtra("widgetTable", -1))
            )
    }
}
