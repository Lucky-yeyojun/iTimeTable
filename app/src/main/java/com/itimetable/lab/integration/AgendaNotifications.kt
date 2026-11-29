package com.itimetable.lab.integration

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.itimetable.lab.LabApplication
import com.itimetable.lab.R
import com.itimetable.lab.data.AgendaEvent
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.MainActivity
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object AgendaNotifications {
    const val ACTIVE_ID = 700100
    const val COUNTDOWN_ID = 700101
    const val EVENT_ID = 700102

    fun allowed(context: Context) =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED)

    fun exact(context: Context) =
        Build.VERSION.SDK_INT < 31 ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun open(context: Context, event: AgendaEvent, start: Long): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .setAction("itimetable.OPEN_AGENDA")
                .setData(Uri.parse("itimetable://agenda/${event.id}/$start"))
                .putExtra("agendaEventId", event.id)
                .putExtra("agendaStart", start)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun channels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("agenda_countdown", "日程倒计时", NotificationManager.IMPORTANCE_LOW)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                }
        )
        manager.createNotificationChannel(
            NotificationChannel("agenda_active", "日程闹钟控制", NotificationManager.IMPORTANCE_HIGH)
                .apply {
                    setSound(null, null)
                    enableVibration(false)
                    description = "显示正在响铃或震动的日程，并提供停止按钮"
                }
        )
        for ((mode, label) in AgendaRules.modes) {
            manager.createNotificationChannel(
                NotificationChannel(
                        "agenda_$mode",
                        "日程 · $label",
                        if (mode == "SILENT") NotificationManager.IMPORTANCE_LOW
                        else NotificationManager.IMPORTANCE_HIGH,
                    )
                    .apply {
                        enableVibration(mode != "SILENT")
                        vibrationPattern = longArrayOf(0, 500, 250, 500)
                        setSound(
                            if (mode == "RING_VIBRATE")
                                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            else null,
                            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                        )
                    }
            )
        }
    }

    fun notifyEvent(context: Context, event: AgendaEvent, start: Long) {
        if (!allowed(context)) return
        channels(context)
        val mode = event.details.alarmMode
        val builder =
            NotificationCompat.Builder(context, ReminderFeedback.channel(context, mode))
                .setSmallIcon(R.drawable.ic_twotone_event_note_24)
                .setContentTitle(event.details.title)
                .setContentText(
                    "日程提醒 · ${if (event.details.allDay) "全天" else event.details.startTime}  ${event.details.location}"
                )
                .setContentIntent(open(context, event, start))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(
                    if (mode == "SILENT") NotificationCompat.PRIORITY_LOW
                    else NotificationCompat.PRIORITY_HIGH
                )
        if (mode == "SILENT") builder.setSilent(true)
        else {
            if (ReminderFeedback.strength(context) > 0)
                builder.setVibrate(ReminderFeedback.timings(ReminderFeedback.strength(context)))
            if (mode == "RING_VIBRATE") builder.setSound(ReminderFeedback.notificationTone(context))
        }
        try {
            NotificationManagerCompat.from(context)
                .notify("agenda.event.${event.id}.$start", EVENT_ID, builder.build())
        } catch (_: SecurityException) {}
    }

    fun countdown(
        context: Context,
        event: AgendaEvent,
        occurrence: AgendaOccurrence,
        now: Instant,
    ) {
        if (!allowed(context)) return
        channels(context)
        val before = now < occurrence.start.toInstant()
        val notification =
            NotificationCompat.Builder(context, "agenda_countdown")
                .setSmallIcon(R.drawable.ic_twotone_event_note_24)
                .setContentTitle(event.details.title + if (before) " · 即将开始" else " · 进行中")
                .setContentText(
                    (if (before) "开始时间 " else "已开始于 ") +
                        (if (event.details.allDay) "全天" else event.details.startTime) +
                        "  " +
                        event.details.location
                )
                .setWhen(occurrence.start.toInstant().toEpochMilli())
                .setShowWhen(true)
                .setUsesChronometer(Build.VERSION.SDK_INT >= 24)
                .apply { if (Build.VERSION.SDK_INT >= 24) setChronometerCountDown(before) }
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(open(context, event, occurrence.start.toInstant().toEpochMilli()))
                .build()
        try {
            NotificationManagerCompat.from(context)
                .notify("agenda.countdown.${event.id}", COUNTDOWN_ID, notification)
        } catch (_: SecurityException) {}
    }
}

// SDK wall-clock alarm type 0 enables waking the device.
@android.annotation.SuppressLint("WrongConstant")
object AgendaScheduler {
    private val lock = Mutex()
    private const val ACTION = "itimetable.AGENDA_REMINDER"

    fun intent(context: Context, event: AgendaEvent, start: Long, phase: String) =
        Intent(context, AgendaReminderReceiver::class.java)
            .setAction(ACTION)
            .setData(Uri.parse("itimetable://alarm/${event.id}/${event.revision}/$start/$phase"))
            .putExtra("eventId", event.id)
            .putExtra("revision", event.revision)
            .putExtra("start", start)
            .putExtra("phase", phase)

    suspend fun reschedule(context: Context, now: Instant = Instant.now()) =
        lock.withLock {
            val repo = (context.applicationContext as LabApplication).repository
            repo.initialize()
            // Read after acquiring the lock: a queued refresh must not restore an older edit.
            val events = repo.dao.agendaEvents()
            val completions = repo.dao.agendaCompletions()
            val alarm = context.getSystemService(AlarmManager::class.java)
            val prefs = context.getSharedPreferences("agenda_schedules", 0)
            prefs.getStringSet("pending", emptySet()).orEmpty().forEach { uri ->
                val old =
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(context, AgendaReminderReceiver::class.java)
                            .setAction(ACTION)
                            .setData(Uri.parse(uri)),
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                    )
                old?.let {
                    alarm.cancel(it)
                    it.cancel()
                }
            }
            val pending = mutableSetOf<String>()
            val visible = mutableSetOf<String>()
            val zone = ZoneId.systemDefault()
            fun schedule(
                event: AgendaEvent,
                occurrence: AgendaOccurrence,
                phase: String,
                at: Instant,
            ) {
                if (at <= now) return
                val message =
                    intent(context, event, occurrence.start.toInstant().toEpochMilli(), phase)
                val p =
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        message,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                pending.add(message.data.toString())
                if (phase == "ALARM")
                    AlarmDiagnostics.record(
                        context,
                        "已安排提醒，精确权限：${AgendaNotifications.exact(context)}",
                    )
                try {
                    if (AgendaNotifications.exact(context)) {
                        if (phase == "ALARM" && event.details.alarmMode != "SILENT")
                            alarm.setAlarmClock(
                                AlarmManager.AlarmClockInfo(
                                    at.toEpochMilli(),
                                    AgendaNotifications.open(
                                        context,
                                        event,
                                        occurrence.start.toInstant().toEpochMilli(),
                                    ),
                                ),
                                p,
                            )
                        else alarm.setExactAndAllowWhileIdle(0, at.toEpochMilli(), p)
                    } else alarm.setAndAllowWhileIdle(0, at.toEpochMilli(), p)
                } catch (_: SecurityException) {
                    alarm.setAndAllowWhileIdle(0, at.toEpochMilli(), p)
                }
            }
            for (event in events) runCatching {
                val d = event.details
                AgendaRules.validate(d)
                if (d.alarmEnabled && AgendaNotifications.allowed(context)) {
                    val delivered =
                        context
                            .getSharedPreferences("agenda_delivered", 0)
                            .getStringSet("keys", emptySet())
                            .orEmpty()
                    val prefix = "${event.id}/${event.revision}/"
                    val consumed =
                        delivered
                            .filter { it.startsWith(prefix) }
                            .mapNotNull { it.substringAfterLast('/').toLongOrNull() }
                            .toSet()
                    val completed =
                        completions
                            .filter { it.eventId == event.id }
                            .map {
                                AgendaRules.occurrence(d, LocalDate.parse(it.occurrenceDate), zone)
                                    .start
                                    .toInstant()
                                    .toEpochMilli()
                            }
                            .toSet()
                    val next = AgendaRules.nextAlarm(d, now, zone, consumed + completed)
                    next?.let {
                        schedule(
                            event,
                            it,
                            "ALARM",
                            maxOf(
                                now.plusMillis(250),
                                it.start.toInstant().minusSeconds(d.alarmAdvanceMinutes * 60L),
                            ),
                        )
                    }
                }
                var countdown =
                    if (d.countdownEnabled) AgendaRules.countdown(d, now, zone) else null
                val excluded =
                    completions.filter { it.eventId == event.id }.map { it.occurrenceDate }.toSet()
                while (
                    countdown != null && countdown.start.toLocalDate().toString() in excluded
                ) countdown = AgendaRules.next(d, countdown.start.toInstant().plusMillis(1), zone)
                countdown?.let {
                    if (AgendaRules.countdownVisible(d, it, now)) {
                        visible.add("agenda.countdown.${event.id}")
                        AgendaNotifications.countdown(context, event, it, now)
                    }
                    schedule(
                        event,
                        it,
                        "COUNTDOWN",
                        it.start.toInstant().minusSeconds(d.countdownBeforeMinutes * 60L),
                    )
                    schedule(event, it, "START", it.start.toInstant())
                    schedule(
                        event,
                        it,
                        "END",
                        it.start.toInstant().plusSeconds(d.countdownAfterMinutes * 60L),
                    )
                }
            }
            prefs.edit().putStringSet("pending", pending).apply()
            context
                .getSystemService(NotificationManager::class.java)
                .activeNotifications
                .filter { it.tag?.startsWith("agenda.countdown.") == true && it.tag !in visible }
                .forEach { NotificationManagerCompat.from(context).cancel(it.tag, it.id) }
            AgendaAlarmService.reconcile(context, events, completions)
        }
}

class AgendaReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = (context.applicationContext as LabApplication).repository
                repo.initialize()
                val event = repo.dao.agendaEvent(intent.getLongExtra("eventId", -1))
                val start = intent.getLongExtra("start", 0)
                if (
                    event != null &&
                        event.revision == intent.getLongExtra("revision", -1) &&
                        repo.dao.agendaCompletion(
                            event.id,
                            Instant.ofEpochMilli(start)
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate()
                                .toString(),
                        ) == null
                ) {
                    val occurrence =
                        AgendaRules.occurrence(
                            event.details,
                            Instant.ofEpochMilli(start)
                                .atZone(ZoneId.systemDefault())
                                .toLocalDate(),
                            ZoneId.systemDefault(),
                        )
                    if (
                        occurrence.start.toInstant().toEpochMilli() == start &&
                            intent.getStringExtra("phase") == "ALARM" &&
                            event.details.alarmEnabled &&
                            Instant.now() >=
                                occurrence.start
                                    .toInstant()
                                    .minusSeconds(event.details.alarmAdvanceMinutes * 60L)
                                    .minusMillis(1000) &&
                            Instant.now() <
                                minOf(
                                    occurrence.start.plusMinutes(5).toInstant(),
                                    occurrence.end.toInstant(),
                                )
                    ) {
                        val key = "${event.id}/${event.revision}/$start"
                        val prefs = context.getSharedPreferences("agenda_delivered", 0)
                        val fresh =
                            synchronized(AgendaReminderReceiver::class.java) {
                                val sent =
                                    prefs.getStringSet("keys", emptySet()).orEmpty().toMutableSet()
                                if (!AgendaNotifications.allowed(context) || key in sent) false
                                else {
                                    val cutoff = System.currentTimeMillis() - 172800000L
                                    sent.removeAll {
                                        (it.substringAfterLast('/').toLongOrNull() ?: 0) < cutoff
                                    }
                                    sent.add(key)
                                    prefs.edit().putStringSet("keys", sent).commit()
                                    true
                                }
                            }
                        if (fresh && AgendaNotifications.allowed(context)) {
                            AlarmDiagnostics.record(context, "闹钟已触发，正在启动输出")
                            if (event.details.alarmMode == "SILENT")
                                AgendaNotifications.notifyEvent(context, event, start)
                            else
                                runCatching {
                                        ContextCompat.startForegroundService(
                                            context,
                                            Intent(context, AgendaAlarmService::class.java)
                                                .putExtra("eventId", event.id)
                                                .putExtra("revision", event.revision)
                                                .putExtra("start", start),
                                        )
                                    }
                                    .onFailure {
                                        AlarmDiagnostics.record(
                                            context,
                                            "后台服务启动受限，已回退系统通知：" + it.javaClass.simpleName,
                                        )
                                        AgendaNotifications.notifyEvent(context, event, start)
                                    }
                        }
                    }
                }
                AgendaScheduler.reschedule(context)
            } catch (e: Exception) {
                android.util.Log.e("Agenda", "Unable to refresh reminder delivery", e)
            } finally {
                result.finish()
            }
        }
    }
}
