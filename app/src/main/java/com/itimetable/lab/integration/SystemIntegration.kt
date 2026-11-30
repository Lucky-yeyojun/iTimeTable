package com.itimetable.lab.integration

import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.itimetable.lab.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.MainActivity
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class RefreshScope {
    NONE,
    WIDGETS,
    ALL,
}

object SystemRefresh {
    private val updates = Mutex()

    suspend fun update(context: Context, snapshot: Snapshot? = null, reminders: Boolean = true) {
        withContext(Dispatchers.IO) {
            updates.withLock {
                val repo = (context.applicationContext as LabApplication).repository
                val cleaned = AgendaCompletion.reconcile(context)
                val data = if (snapshot == null || cleaned) repo.snapshot() else snapshot
                ReminderFeedback.cache(context, data.settings)
                Widgets.update(context, repo, data)
                if (reminders) {
                    Reminders.schedule(context, data)
                    AgendaScheduler.reschedule(context)
                }
            }
        }
    }
}

class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WidgetClock.changed(intent.action)
                SystemRefresh.update(context)
            } finally {
                result.finish()
            }
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        AgendaNotifications.channels(context)
        val mode = intent.getIntExtra("silenceMode", 0)
        val feedbackMode = if (mode == 1) "SILENT" else if (mode == 2) "VIBRATE" else "RING_VIBRATE"
        val outputStarted =
            if (feedbackMode == "SILENT" || !AgendaNotifications.allowed(context)) false
            else
                runCatching {
                        androidx.core.content.ContextCompat.startForegroundService(
                            context,
                            Intent(context, AgendaAlarmService::class.java)
                                .setAction("COURSE")
                                .putExtras(intent),
                        )
                        true
                    }
                    .getOrDefault(false)
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(
                    context,
                    if (outputStarted) "agenda_active"
                    else ReminderFeedback.channel(context, feedbackMode),
                )
                .setSmallIcon(R.drawable.ic_twotone_school_24)
                .setContentTitle(intent.getStringExtra("title") ?: "课程提醒")
                .setContentText(intent.getStringExtra("body"))
                .setStyle(NotificationCompat.BigTextStyle().bigText(intent.getStringExtra("body")))
                .setContentIntent(open)
                .setOngoing(intent.getBooleanExtra("ongoing", false))
                .setAutoCancel(!intent.getBooleanExtra("ongoing", false))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .apply {
                    if (outputStarted || feedbackMode == "SILENT") setSilent(true)
                    else {
                        if (ReminderFeedback.strength(context) > 0)
                            setVibrate(ReminderFeedback.timings(ReminderFeedback.strength(context)))
                        if (feedbackMode == "RING_VIBRATE")
                            setSound(ReminderFeedback.notificationTone(context))
                    }
                }
                .build()
        try {
            if (
                mode > 0 &&
                    (Build.VERSION.SDK_INT < 24 || manager.isNotificationPolicyAccessGranted)
            ) {
                val audio =
                    context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                audio.ringerMode =
                    if (mode == 1) android.media.AudioManager.RINGER_MODE_SILENT
                    else android.media.AudioManager.RINGER_MODE_VIBRATE
            }
            NotificationManagerCompat.from(context)
                .notify(intent.getIntExtra("notificationId", 1), notification)
        } catch (_: SecurityException) {}
    }
}

// SDK wall-clock alarm type 0 enables waking the device.
@android.annotation.SuppressLint("WrongConstant")
object Reminders {
    fun schedule(context: Context, data: Snapshot) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = context.getSharedPreferences("scheduled_alarms", 0)
        prefs.getStringSet("ids", emptySet()).orEmpty().forEach { s ->
            val p =
                PendingIntent.getBroadcast(
                    context,
                    s.toInt(),
                    Intent(context, ReminderReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )
            if (p != null) {
                alarms.cancel(p)
                p.cancel()
            }
        }
        val ids = mutableSetOf<String>()
        val now = ZonedDateTime.now()
        val startEnabled = data.settings["reminder"] == "true"
        val endEnabled = data.settings["endReminder"] == "true"
        if (startEnabled || endEnabled)
            for (offset in 0..7) {
                val date = now.toLocalDate().plusDays(offset.toLong())
                val week = Rules.week(data.table.startDate, date)
                data.courses
                    .filter { data.importBatches.none { b -> !b.mondayConfirmed } }
                    .forEach { c ->
                        c.sessions.forEachIndexed { idx, session ->
                            val m = session.meeting
                            if (m.day == date.dayOfWeek.value && Rules.active(m, week))
                                for (isEnd in listOf(false, true)) {
                                    if (isEnd && !endEnabled || !isEnd && !startEnabled) continue
                                    val time =
                                        if (isEnd) {
                                            if (m.ownTime) m.endTime
                                            else
                                                data.times
                                                    .getOrNull(m.startNode + m.step - 2)
                                                    ?.second
                                        } else {
                                            if (m.ownTime) m.startTime
                                            else data.times.getOrNull(m.startNode - 1)?.first
                                        }
                                    val local =
                                        runCatching { LocalTime.parse(time) }.getOrNull()
                                            ?: continue
                                    val mins =
                                        data.settings[
                                                if (isEnd) "endMinutes" else "reminderMinutes"]
                                            ?.toLongOrNull() ?: if (isEnd) 0L else 20L
                                    val at = date.atTime(local).atZone(now.zone).minusMinutes(mins)
                                    if (!at.isAfter(now)) continue
                                    val id = "${c.course.id}:$idx:$date:$isEnd".hashCode()
                                    ids += id.toString()
                                    val intent =
                                        Intent(context, ReminderReceiver::class.java)
                                            .putExtra(
                                                "ongoing",
                                                data.settings["reminderOngoing"] == "true",
                                            )
                                            .putExtra(
                                                "silenceMode",
                                                if (isEnd) 0
                                                else
                                                    data.settings["silenceMode"]?.toIntOrNull() ?: 0,
                                            )
                                            .putExtra("notificationId", id)
                                            .putExtra(
                                                "title",
                                                c.course.name + if (isEnd) " · 下课提醒" else " · 上课提醒",
                                            )
                                            .putExtra(
                                                "body",
                                                "${if(isEnd)"下课" else "上课"}时间 $local  ${m.room}\n${m.teacher}",
                                            )
                                    val pending =
                                        PendingIntent.getBroadcast(
                                            context,
                                            id,
                                            intent,
                                            PendingIntent.FLAG_UPDATE_CURRENT or
                                                PendingIntent.FLAG_IMMUTABLE,
                                        )
                                    if (
                                        Build.VERSION.SDK_INT < 31 ||
                                            alarms.canScheduleExactAlarms()
                                    )
                                        alarms.setExactAndAllowWhileIdle(
                                            0,
                                            at.toInstant().toEpochMilli(),
                                            pending,
                                        )
                                    else
                                        alarms.setAndAllowWhileIdle(
                                            0,
                                            at.toInstant().toEpochMilli(),
                                            pending,
                                        )
                                }
                        }
                    }
            }
        prefs.edit().putStringSet("ids", ids).apply()
        val next = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusMinutes(1)
        val daily =
            PendingIntent.getBroadcast(
                context,
                900001,
                Intent(context, RefreshReceiver::class.java).setAction("com.itimetable.lab.DAILY"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        alarms.setAndAllowWhileIdle(0, next.toInstant().toEpochMilli(), daily)
    }
}

open class WeekWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemRefresh.update(context, reminders = false)
            } finally {
                result.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        newOptions: android.os.Bundle,
    ) {
        onUpdate(context, manager, intArrayOf(id))
    }
}

class AgendaDayWidget : WeekWidget()

class AgendaWeekWidget : WeekWidget()

open class TodayWidget : WeekWidget()

open class NextWidget : WeekWidget()

open class ListWidget : WeekWidget()

object Widgets {
    suspend fun update(
        context: Context,
        repo: Repository,
        current: Snapshot,
        today: LocalDate = LocalDate.now(),
        widgetIds: Set<Int>? = null,
    ) {
        val manager = AppWidgetManager.getInstance(context)
        WeekWidgetPreviews.publish(context, current)
        listOf(
                WeekWidget::class.java,
                AgendaDayWidget::class.java,
                AgendaWeekWidget::class.java,
                TodayWidget::class.java,
                NextWidget::class.java,
                ListWidget::class.java,
            )
            .forEach { cls ->
                val ids =
                    (manager.getAppWidgetIds(ComponentName(context, cls)).toList() +
                            manager
                                .getAppWidgetIds(
                                    ComponentName(
                                        context,
                                        com.itimetable.lab.domain.compatibilityInstallationId() +
                                            ".integration." +
                                            cls.simpleName,
                                    )
                                )
                                .toList())
                        .distinct()
                        .filter { widgetIds == null || it in widgetIds }
                if (ids.isNotEmpty()) WidgetClock.schedule(context)
                if (cls == AgendaWeekWidget::class.java) {
                    ids.forEach { AgendaWeekWidgets.update(context, current, it, today) }
                    return@forEach
                }
                if (cls == AgendaDayWidget::class.java) {
                    ids.forEach { AgendaDayWidgets.update(context, current, it, today) }
                    return@forEach
                }
                ids.forEach { id ->
                    val wanted = current.settings["widget.$id.table"]?.toLongOrNull()
                    val t = current.tables.find { it.id == wanted } ?: current.table
                    val data =
                        if (t.id == current.table.id) current
                        else
                            current.copy(
                                table = t,
                                style = repo.style(t),
                                times =
                                    repo.times(current.timeTables.find { it.id == t.timeTableId }),
                                courses = repo.dao.courses(t.id),
                                importBatches = repo.dao.importBatches(t.id),
                                importNotes = repo.dao.importNotes(t.id),
                            )
                    val views =
                        RemoteViews(
                            context.packageName,
                            if (cls == WeekWidget::class.java) R.layout.widget_week
                            else if (
                                cls == TodayWidget::class.java ||
                                    cls == NextWidget::class.java ||
                                    cls == ListWidget::class.java
                            )
                                R.layout.widget_course
                            else R.layout.widget,
                        )
                    val look =
                        if (cls == WeekWidget::class.java) data.style
                        else
                            WidgetStyles.get(
                                current.settings,
                                if (cls == WeekWidget::class.java) "week"
                                else if (
                                    cls == AgendaDayWidget::class.java ||
                                        cls == AgendaWeekWidget::class.java
                                )
                                    "day"
                                else "courseDay",
                            )
                    val dark =
                        if (cls == WeekWidget::class.java) WeekWidgetAppearance.dark(context, data)
                        else current.settings["widget.$id.dark"] == "true"
                    val widgetBackground =
                        if (dark && cls != WeekWidget::class.java) 0xff202430.toInt()
                        else
                            runCatching { Color.parseColor(look.background) }
                                .getOrDefault(0xfff5f5fc.toInt())
                    val headerColor =
                        if (dark) Color.WHITE
                        else if (
                            cls == AgendaDayWidget::class.java ||
                                cls == AgendaWeekWidget::class.java
                        )
                            0xff17191e.toInt()
                        else look.textColor
                    views.setInt(
                        R.id.widget_root,
                        "setBackgroundResource",
                        if (dark) R.drawable.widget_surface_dark else R.drawable.widget_surface,
                    )
                    if (
                        Build.VERSION.SDK_INT >= 31 &&
                            cls != AgendaDayWidget::class.java &&
                            cls != AgendaWeekWidget::class.java
                    )
                        views.setColorStateList(
                            R.id.widget_root,
                            "setBackgroundTintList",
                            android.content.res.ColorStateList.valueOf(widgetBackground),
                        )
                    views.setTextColor(R.id.widget_title, headerColor)
                    views.setTextColor(
                        R.id.widget_empty,
                        if (dark) 0xffd0d3e0.toInt() else 0xff646778.toInt(),
                    )
                    val weekOffset = current.settings["widget.$id.weekOffset"]?.toIntOrNull() ?: 0
                    val week =
                        WeekWidgetLayout.week(
                            if (data.importBatches.any { !it.mondayConfirmed }) 1
                            else Rules.week(data.table.startDate, today),
                            weekOffset,
                            data.table.maxWeek,
                        )
                    views.setViewVisibility(R.id.widget_add, android.view.View.VISIBLE)
                    views.setImageViewResource(
                        R.id.widget_add_icon,
                        if (dark) R.drawable.widget_add_light else R.drawable.ic_outline_add_24,
                    )
                    val agendaWidget =
                        cls == AgendaDayWidget::class.java || cls == AgendaWeekWidget::class.java
                    val createAction = if (agendaWidget) "add_schedule" else "add_course"
                    val create =
                        Intent(context, MainActivity::class.java)
                            .setAction(createAction)
                            .setData(android.net.Uri.parse("itimetablelab://$createAction/$id"))
                            .putExtra("action", createAction)
                            .addFlags(
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            )
                    if (!agendaWidget) create.putExtra("widgetTable", t.id)
                    views.setOnClickPendingIntent(
                        R.id.widget_add,
                        PendingIntent.getActivity(
                            context,
                            id + 900000,
                            create,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                    views.setTextViewText(
                        R.id.widget_title,
                        "${today.monthValue}月${today.dayOfMonth}日 周${Rules.dayNames[today.dayOfWeek.value-1]}",
                    )
                    views.setTextViewText(
                        R.id.widget_subtitle,
                        when (cls) {
                            AgendaWeekWidget::class.java -> "本周日程"
                            AgendaDayWidget::class.java -> "今天"
                            WeekWidget::class.java -> "本周课表 · 第 $week 周"
                            else -> "今日课表 · 第 $week 周"
                        },
                    )
                    views.setTextColor(R.id.widget_title, headerColor)
                    views.setTextColor(
                        R.id.widget_subtitle,
                        if (dark) 0xffc6c9d0.toInt() else 0xff777a80.toInt(),
                    )
                    views.setTextViewText(R.id.widget_empty, if (agendaWidget) "暂无日程" else "暂无课程")
                    if (!agendaWidget && data.importBatches.any { !it.mondayConfirmed }) {
                        views.setTextViewText(R.id.widget_title, "首周日期待设置")
                        views.setTextViewText(R.id.widget_subtitle, "请在 App 确认首周周一")
                        views.setTextViewText(R.id.widget_empty, "确认日期后显示当天课程")
                    }
                    views.setTextColor(R.id.widget_next, headerColor)
                    views.setImageViewBitmap(
                        R.id.widget_calendar,
                        WidgetArtwork.calendar(today, dark),
                    )
                    val tomorrow = today.plusDays(1)
                    val nextAgenda =
                        current.agendaEvents
                            .flatMap { event ->
                                AgendaRules.onDate(event.details, tomorrow, ZoneId.systemDefault())
                                    .map { it.start to event.details.title }
                            }
                            .minByOrNull { it.first }
                    val tomorrowWeek = Rules.week(data.table.startDate, tomorrow)
                    val tomorrowCourse =
                        data.courses
                            .flatMap { c -> c.sessions.map { c to it.meeting } }
                            .filter {
                                it.second.day == tomorrow.dayOfWeek.value &&
                                    Rules.active(it.second, tomorrowWeek)
                            }
                            .minByOrNull { it.second.startNode }
                    views.setTextViewText(
                        R.id.widget_next,
                        if (agendaWidget) {
                            if (nextAgenda != null) "明天\n${nextAgenda.second}" else "明天\n暂无日程"
                        } else
                            tomorrowCourse?.let {
                                "明日课程\n${it.first.course.name} · ${it.second.room}"
                            } ?: "明日课程\n暂无课程",
                    )
                    val options = manager.getAppWidgetOptions(id)
                    val widgetWidth =
                        if (cls == WeekWidget::class.java)
                            WeekWidgetAppearance.width(context, options)
                        else
                            options
                                .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320)
                                .coerceAtLeast(120)
                    val widgetHeight =
                        if (cls == WeekWidget::class.java)
                            WeekWidgetAppearance.height(context, options)
                        else
                            options
                                .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 300)
                                .coerceAtLeast(100)
                    views.setViewVisibility(
                        R.id.widget_footer,
                        if (
                            com.itimetable.lab.domain.WidgetRules.showFooter(
                                widgetWidth,
                                widgetHeight,
                            ) && cls != WeekWidget::class.java
                        )
                            android.view.View.VISIBLE
                        else android.view.View.GONE,
                    )
                    if (cls == WeekWidget::class.java) {
                        views.setViewVisibility(R.id.widget_subtitle, android.view.View.VISIBLE)
                        views.setViewVisibility(
                            R.id.widget_week_navigation,
                            if (widgetHeight >= 260) android.view.View.VISIBLE
                            else android.view.View.GONE,
                        )
                        views.setViewVisibility(R.id.widget_week_header, android.view.View.VISIBLE)
                        views.setImageViewBitmap(
                            R.id.widget_week_header,
                            WeekWidgetRenderer(
                                    data,
                                    week,
                                    dark,
                                    widgetWidth - 16,
                                    WeekWidgetAppearance.bodyHeight(widgetHeight),
                                    today,
                                )
                                .header(),
                        )
                        views.setTextViewText(R.id.widget_week_label, "第 $week 周 · 点此返回本周")
                        listOf(
                                R.id.widget_previous to -1,
                                R.id.widget_next_week to 1,
                                R.id.widget_week_label to 0,
                            )
                            .forEach { (control, delta) ->
                                val action =
                                    Intent(context, WidgetActionReceiver::class.java)
                                        .setData(
                                            android.net.Uri.parse(
                                                "itimetable://widget/$id/week/$delta"
                                            )
                                        )
                                        .putExtra("widgetId", id)
                                        .putExtra("weekDelta", delta)
                                views.setOnClickPendingIntent(
                                    control,
                                    PendingIntent.getBroadcast(
                                        context,
                                        id * 10 + delta,
                                        action,
                                        PendingIntent.FLAG_UPDATE_CURRENT or
                                            PendingIntent.FLAG_IMMUTABLE,
                                    ),
                                )
                            }
                    }
                    views.setViewVisibility(R.id.widget_image, android.view.View.GONE)
                    views.setViewVisibility(R.id.widget_list, android.view.View.VISIBLE)
                    val collection = true
                    if (collection) {
                        val service =
                            Intent(context, CourseWidgetService::class.java)
                                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                                .putExtra("widgetDate", today.toString())
                                .setData(
                                    android.net.Uri.parse("itimetablelab://widget/$id/date/$today")
                                )
                        if (cls == WeekWidget::class.java)
                            service
                                .putExtra("weekWidth", widgetWidth - 16)
                                .putExtra(
                                    "weekHeight",
                                    WeekWidgetAppearance.bodyHeight(widgetHeight),
                                )
                                .setData(
                                    android.net.Uri.parse(
                                        "itimetablelab://widget/$id/week/${widgetWidth}x$widgetHeight/date/$today"
                                    )
                                )
                        views.setRemoteAdapter(R.id.widget_list, service)
                        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
                        views.setPendingIntentTemplate(
                            R.id.widget_list,
                            PendingIntent.getBroadcast(
                                context,
                                id,
                                Intent(context, WidgetActionReceiver::class.java),
                                PendingIntent.FLAG_UPDATE_CURRENT or
                                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE
                                    else 0,
                            ),
                        )
                    }
                    val launch =
                        Intent(context, MainActivity::class.java).putExtra("widgetTable", t.id)
                    views.setOnClickPendingIntent(
                        R.id.widget_root,
                        PendingIntent.getActivity(
                            context,
                            id,
                            launch,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                    if (
                        android.os.Build.VERSION.SDK_INT >= 31 &&
                            !(cls == WeekWidget::class.java &&
                                WeekWidgetAppearance.usesDisplayProfile(options))
                    ) {
                        val sizes =
                            options
                                .getParcelableArrayList<android.util.SizeF>(
                                    AppWidgetManager.OPTION_APPWIDGET_SIZES
                                )
                                .orEmpty()
                                .distinct()
                                .take(16)
                        if (sizes.isNotEmpty()) {
                            val variants =
                                sizes.associateWith { size ->
                                    views.clone().apply {
                                        if (cls == WeekWidget::class.java) {
                                            val sizedService =
                                                Intent(context, CourseWidgetService::class.java)
                                                    .putExtra(
                                                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                                                        id,
                                                    )
                                                    .putExtra("widgetDate", today.toString())
                                                    .putExtra("weekWidth", size.width.toInt() - 16)
                                                    .putExtra(
                                                        "weekHeight",
                                                        WeekWidgetAppearance.bodyHeight(
                                                            size.height.toInt()
                                                        ),
                                                    )
                                                    .setData(
                                                        android.net.Uri.parse(
                                                            "itimetablelab://widget/$id/week/${size.width}x${size.height}/date/$today"
                                                        )
                                                    )
                                            setRemoteAdapter(R.id.widget_list, sizedService)
                                            setViewVisibility(
                                                R.id.widget_subtitle,
                                                android.view.View.VISIBLE,
                                            )
                                            setViewVisibility(
                                                R.id.widget_week_header,
                                                android.view.View.VISIBLE,
                                            )
                                            setViewVisibility(
                                                R.id.widget_week_navigation,
                                                if (size.height >= 260) android.view.View.VISIBLE
                                                else android.view.View.GONE,
                                            )
                                            setImageViewBitmap(
                                                R.id.widget_week_header,
                                                WeekWidgetRenderer(
                                                        data,
                                                        week,
                                                        dark,
                                                        size.width.toInt() - 16,
                                                        WeekWidgetAppearance.bodyHeight(
                                                            size.height.toInt()
                                                        ),
                                                        today,
                                                    )
                                                    .header(),
                                            )
                                        }
                                        setViewVisibility(
                                            R.id.widget_footer,
                                            if (
                                                com.itimetable.lab.domain.WidgetRules.showFooter(
                                                    size.width.toInt(),
                                                    size.height.toInt(),
                                                ) && cls != WeekWidget::class.java
                                            )
                                                android.view.View.VISIBLE
                                            else android.view.View.GONE,
                                        )
                                    }
                                }
                            manager.updateAppWidget(id, RemoteViews(variants))
                        } else manager.updateAppWidget(id, views)
                    } else manager.updateAppWidget(id, views)
                    if (collection) manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
                }
            }
    }

    fun render(
        data: Snapshot,
        mode: Int,
        dark: Boolean = false,
        hostWidth: Int = 360,
        hostHeight: Int = 500,
    ): Bitmap {
        if (mode == 0)
            return WeekWidgetRenderer(
                    data,
                    (if (data.importBatches.any { !it.mondayConfirmed }) 1
                        else Rules.week(data.table.startDate))
                        .coerceIn(1, data.table.maxWeek),
                    dark,
                    hostWidth - 24,
                )
                .preview()
        val projected =
            data.courses +
                AgendaProjection.courses(
                    data,
                    Rules.week(data.table.startDate).coerceIn(1, data.table.maxWeek),
                )
        val today = LocalDate.now()
        val week = Rules.week(data.table.startDate)
        val sessions =
            projected
                .flatMap { c -> c.sessions.map { c to it.meeting } }
                .filter { it.second.day == today.dayOfWeek.value && Rules.active(it.second, week) }
                .sortedBy { it.second.startNode }
        val bitmap = Bitmap.createBitmap(640, 580, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(
            if (dark) 0xff202430.toInt()
            else runCatching { Color.parseColor(data.style.background) }.getOrDefault(Color.WHITE)
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun label(value: String, x: Float, y: Float, size: Float, color: Int) {
            paint.color = color
            paint.textSize = size
            canvas.drawText(value, x, y, paint)
        }
        val ink = if (dark) Color.WHITE else 0xff252b3a.toInt()
        label("今日课表", 24f, 40f, 28f, ink)
        if (sessions.isEmpty()) label("今天暂无课程", 24f, 100f, 24f, ink)
        sessions.take(4).forEachIndexed { index, (course, meeting) ->
            val y = 64f + index * 124f
            val color =
                runCatching { Color.parseColor(course.course.color) }
                    .getOrDefault(0xff6088dc.toInt())
            paint.color =
                androidx.core.graphics.ColorUtils.blendARGB(
                    if (dark) 0xff252932.toInt() else Color.WHITE,
                    color,
                    if (dark) .25f else .18f,
                )
            canvas.drawRoundRect(110f, y, 620f, y + 110f, 24f, 24f, paint)
            paint.color = color
            canvas.drawRoundRect(128f, y + 18, 136f, y + 90, 4f, 4f, paint)
            val start =
                if (meeting.ownTime) meeting.startTime
                else data.times.getOrNull(meeting.startNode - 1)?.first.orEmpty()
            label(
                if (data.style.showTime) start
                else "${meeting.startNode}–${meeting.startNode+meeting.step-1}节",
                12f,
                y + 30f,
                21f,
                ink,
            )
            val title =
                android.text.TextUtils.ellipsize(
                        course.course.name,
                        android.text.TextPaint(paint).apply {
                            textSize = data.style.itemTextSize.coerceIn(13, 18) * 2f
                        },
                        440f,
                        android.text.TextUtils.TruncateAt.END,
                    )
                    .toString()
            label(title, 152f, y + 39f, data.style.itemTextSize.coerceIn(13, 18) * 2f, ink)
            val details =
                listOf(
                        "第 ${meeting.startNode}–${meeting.startNode+meeting.step-1} 节",
                        if (data.style.showLocation) meeting.room else "",
                        if (data.style.showTeacher) meeting.teacher else "",
                    )
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            label(
                details.take(26),
                152f,
                y + 77f,
                20f,
                if (dark) 0xffbec6d4.toInt() else 0xff687286.toInt(),
            )
        }
        return bitmap
    }
}
