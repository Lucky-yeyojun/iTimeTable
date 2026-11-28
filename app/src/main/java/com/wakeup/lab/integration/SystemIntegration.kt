package com.wakeup.lab.integration

import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.wakeup.lab.*
import com.wakeup.lab.data.*
import com.wakeup.lab.domain.*
import com.wakeup.lab.ui.MainActivity
import java.time.*
import kotlinx.coroutines.*

enum class RefreshScope { NONE, WIDGETS, ALL }

object SystemRefresh {
    suspend fun update(context: Context, snapshot: Snapshot? = null, reminders: Boolean = true) {
        withContext(Dispatchers.IO) {
            val repo = (context.applicationContext as LabApplication).repository
            val data = snapshot ?: repo.snapshot()
            Widgets.update(context, repo, data)
            if (reminders) Reminders.schedule(context, data)
        }
    }
}

class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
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
        if (Build.VERSION.SDK_INT >= 26)
            manager.createNotificationChannel(
                NotificationChannel("courses", "课程提醒", NotificationManager.IMPORTANCE_HIGH)
            )
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(context, "courses")
                .setSmallIcon(R.drawable.ic_twotone_school_24)
                .setContentTitle(intent.getStringExtra("title") ?: "课程提醒")
                .setContentText(intent.getStringExtra("body"))
                .setStyle(NotificationCompat.BigTextStyle().bigText(intent.getStringExtra("body")))
                .setContentIntent(open)
                .setOngoing(intent.getBooleanExtra("ongoing", false))
                .setAutoCancel(!intent.getBooleanExtra("ongoing", false))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
        try {
            val mode = intent.getIntExtra("silenceMode", 0)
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
                data.courses.forEach { c ->
                    c.sessions.forEachIndexed { idx, session ->
                        val m = session.meeting
                        if (m.day == date.dayOfWeek.value && Rules.active(m, week))
                            for (isEnd in listOf(false, true)) {
                                if (isEnd && !endEnabled || !isEnd && !startEnabled) continue
                                val time =
                                    if (isEnd) {
                                        if (m.ownTime) m.endTime
                                        else data.times.getOrNull(m.startNode + m.step - 2)?.second
                                    } else {
                                        if (m.ownTime) m.startTime
                                        else data.times.getOrNull(m.startNode - 1)?.first
                                    }
                                val local =
                                    runCatching { LocalTime.parse(time) }.getOrNull() ?: continue
                                val mins =
                                    data.settings[if (isEnd) "endMinutes" else "reminderMinutes"]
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
                                            else data.settings["silenceMode"]?.toIntOrNull() ?: 0,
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
                                if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
                                    alarms.setExactAndAllowWhileIdle(
                                        AlarmManager.RTC_WAKEUP,
                                        at.toInstant().toEpochMilli(),
                                        pending,
                                    )
                                else
                                    alarms.setAndAllowWhileIdle(
                                        AlarmManager.RTC_WAKEUP,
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
                Intent(context, RefreshReceiver::class.java).setAction("com.wakeup.lab.DAILY"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), daily)
    }
}

open class WeekWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemRefresh.update(context)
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

class TodayWidget : WeekWidget()

class NextWidget : WeekWidget()

class ListWidget : WeekWidget()

object Widgets {
    suspend fun update(context: Context, repo: Repository, current: Snapshot) {
        val manager = AppWidgetManager.getInstance(context)
        listOf(
                WeekWidget::class.java,
                TodayWidget::class.java,
                NextWidget::class.java,
                ListWidget::class.java,
            )
            .forEach { cls ->
                val ids = manager.getAppWidgetIds(ComponentName(context, cls))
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
                            )
                    val views = RemoteViews(context.packageName, R.layout.widget)
                    val look =
                        WidgetStyles.get(
                            current.settings,
                            if (cls == WeekWidget::class.java) "week" else "day",
                        )
                    val dark = current.settings["widget.$id.dark"] == "true"
                    val widgetBackground =
                        if (dark) 0xff202430.toInt()
                        else
                            runCatching { Color.parseColor(look.background) }
                                .getOrDefault(0xfff5f5fc.toInt())
                    views.setInt(R.id.widget_root, "setBackgroundColor", widgetBackground)
                    views.setTextColor(R.id.widget_title, if (dark) Color.WHITE else look.textColor)
                    views.setTextColor(
                        R.id.widget_empty,
                        if (dark) 0xffd0d3e0.toInt() else 0xff646778.toInt(),
                    )
                    val week = Rules.week(data.table.startDate).coerceIn(1, data.table.maxWeek)
                    views.setTextViewText(
                        R.id.widget_title,
                        when (cls) {
                            TodayWidget::class.java -> "今日课程"
                            ListWidget::class.java -> "今日课程"
                            NextWidget::class.java -> "近日课程"
                            else -> data.table.name + " · 第 $week 周"
                        },
                    )
                    val bitmap =
                        render(
                            data.copy(style = look),
                            if (cls == WeekWidget::class.java) 0
                            else if (cls == TodayWidget::class.java) 1
                            else if (cls == ListWidget::class.java) 3 else 2,
                            current.settings["widget.$id.dark"] == "true",
                        )
                    views.setImageViewBitmap(R.id.widget_image, bitmap)
                    val collection = cls != WeekWidget::class.java
                    views.setViewVisibility(
                        R.id.widget_image,
                        if (collection) android.view.View.GONE else android.view.View.VISIBLE,
                    )
                    views.setViewVisibility(
                        R.id.widget_list,
                        if (collection) android.view.View.VISIBLE else android.view.View.GONE,
                    )
                    if (collection) {
                        val service =
                            Intent(context, CourseWidgetService::class.java)
                                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                                .setData(android.net.Uri.parse("wakeuplab://widget/$id"))
                        views.setRemoteAdapter(R.id.widget_list, service)
                        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
                        views.setPendingIntentTemplate(
                            R.id.widget_list,
                            PendingIntent.getActivity(
                                context,
                                id,
                                Intent(context, MainActivity::class.java),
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
                    manager.updateAppWidget(id, views)
                    if (collection) manager.notifyAppWidgetViewDataChanged(id, R.id.widget_list)
                }
            }
    }

    fun render(data: Snapshot, mode: Int, dark: Boolean = false): Bitmap {
        val style = data.style
        val width = 720
        val height =
            if (mode == 0) maxOf(700, minOf(2000, data.table.nodes * style.itemHeight * 2 + 56))
            else 460
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(
            if (dark) 0xff202430.toInt()
            else runCatching { Color.parseColor(style.background) }.getOrDefault(0xfff5f5fc.toInt())
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = if (dark) Color.WHITE else style.textColor
        fun label(s: String, x: Float, y: Float, size: Float = 20f, tint: Int = text) {
            paint.color = tint
            paint.textSize = size
            canvas.drawText(s, x, y, paint)
        }
        if (mode == 0) {
            val left = 40f
            val top = 56f
            val days =
                (if (style.sundayFirst) listOf(7, 1, 2, 3, 4, 5, 6)
                    else
                        List(7) {
                            (Rules.date(data.table.startDate).dayOfWeek.value - 1 + it) % 7 + 1
                        })
                    .filter { (it != 6 || style.showSat) && (it != 7 || style.showSun) }
            val col = (width - left) / days.size
            val rows = data.table.nodes
            val rh = (height - top) / rows
            val week = Rules.week(data.table.startDate).coerceIn(1, data.table.maxWeek)
            days.forEachIndexed { i, d ->
                label(Rules.dayNames[d - 1], left + col * i + col / 2 - 8, 30f)
            }
            for (n in 1..rows) label("$n", 10f, top + (n - .4f) * rh, 18f)
            data.courses.forEach { c ->
                c.sessions
                    .filter {
                        (Rules.active(it.meeting, week) || style.showOtherWeekCourse) &&
                            it.meeting.startNode <= rows &&
                            it.meeting.day in days
                    }
                    .forEach { s ->
                        val m = s.meeting
                        val x = left + days.indexOf(m.day) * col
                        val y = top + (m.startNode - 1) * rh
                        val bottom = minOf(height.toFloat(), y + rh * m.step - 3)
                        val color =
                            runCatching { Color.parseColor(c.course.color) }
                                .getOrDefault(0xffa197d4.toInt())
                        val opacity =
                            if (Rules.active(m, week)) 1f else style.otherWeekCourseAlpha / 100f
                        paint.color =
                            (color and 0xffffff) or
                                ((style.itemAlpha * 255 / 100 * opacity).toInt() shl 24)
                        canvas.drawRoundRect(
                            x + 2,
                            y,
                            col + x - 2,
                            bottom,
                            style.radius * 2f,
                            style.radius * 2f,
                            paint,
                        )
                        paint.color = style.strokeColor
                        paint.alpha = (Color.alpha(style.strokeColor) * opacity).toInt()
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 2f
                        canvas.drawRoundRect(
                            x + 2,
                            y,
                            col + x - 2,
                            bottom,
                            style.radius * 2f,
                            style.radius * 2f,
                            paint,
                        )
                        paint.style = Paint.Style.FILL
                        paint.alpha = 255
                        val content =
                            buildList {
                                    if (!Rules.active(m, week)) add("[非本周]")
                                    if (style.showTime)
                                        add(
                                            if (m.ownTime) m.startTime
                                            else
                                                data.times
                                                    .getOrNull(m.startNode - 1)
                                                    ?.first
                                                    .orEmpty()
                                        )
                                    add(c.course.name)
                                    if (style.showLocation && m.room.isNotBlank()) add("@${m.room}")
                                    if (style.showTeacher && m.teacher.isNotBlank()) add(m.teacher)
                                }
                                .joinToString("\n")
                        val textPaint =
                            android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                textSize = style.itemTextSize * 2f
                                this.color = style.courseTextColor
                                this.alpha = (255 * opacity).toInt()
                            }
                        val layout =
                            android.text.StaticLayout.Builder.obtain(
                                    content,
                                    0,
                                    content.length,
                                    textPaint,
                                    (col - 12).toInt().coerceAtLeast(1),
                                )
                                .setIncludePad(false)
                                .build()
                        canvas.save()
                        canvas.clipRect(x + 2, y, x + col - 2, bottom)
                        canvas.translate(x + 6, y + 6)
                        layout.draw(canvas)
                        canvas.restore()
                    }
            }
        } else {
            var y = 32f
            var count = 0
            for (offset in 0 until if (mode == 3) 1 else mode) {
                val date = LocalDate.now().plusDays(offset.toLong())
                val week = Rules.week(data.table.startDate, date)
                label(if (offset == 0) "今天  $date" else "明天  $date", 20f, y, 23f)
                y += 38
                val sessions =
                    data.courses
                        .flatMap { c -> c.sessions.map { c to it.meeting } }
                        .filter {
                            it.second.day == date.dayOfWeek.value && Rules.active(it.second, week)
                        }
                        .sortedBy { it.second.startNode }
                sessions.forEach { (c, m) ->
                    if (y < height - 24) {
                        label(
                            c.course.name.take(16),
                            24f,
                            y,
                            style.itemTextSize * 2f,
                            if (dark) Color.WHITE else style.courseTextColor,
                        )
                        val time =
                            if (m.ownTime) m.startTime
                            else data.times.getOrNull(m.startNode - 1)?.first.orEmpty()
                        label(
                            listOf(
                                    if (style.showTime) time else "",
                                    if (style.showLocation) m.room.take(12) else "",
                                    if (style.showTeacher) m.teacher.take(8) else "",
                                )
                                .filter { it.isNotBlank() }
                                .joinToString("  "),
                            360f,
                            y,
                            (style.itemTextSize - 1) * 2f,
                        )
                        y += 46
                        count++
                    }
                }
                if (sessions.isEmpty()) {
                    label("没有课程哦", 24f, y, 22f)
                    y += 40
                }
                y += 18
            }
        }
        return bmp
    }
}
