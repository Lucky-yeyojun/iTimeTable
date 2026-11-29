package com.itimetable.lab.integration

import android.app.*
import android.content.*
import android.os.Build
import androidx.core.content.ContextCompat
import java.time.*
import java.util.TimeZone
import kotlinx.coroutines.*

/** Explicit midnight alarm plus live date broadcasts; no permanent background service. */
@android.annotation.SuppressLint("WrongConstant")
object WidgetClock {
    private var lastDay = LocalDate.now()

    fun register(context: Context) {
        ContextCompat.registerReceiver(
            context,
            WidgetClockReceiver(),
            IntentFilter().apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    fun changed(action: String?): Boolean {
        if (action == Intent.ACTION_TIMEZONE_CHANGED) TimeZone.setDefault(null)
        val now = LocalDate.now()
        val change = action != Intent.ACTION_TIME_TICK || lastDay != now
        lastDay = now
        return change
    }

    fun schedule(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val pending =
            PendingIntent.getBroadcast(
                context,
                7823,
                Intent(context, WidgetClockReceiver::class.java).setAction("itimetable.WIDGET_DAY"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val at =
            LocalDate.now()
                .plusDays(1)
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        try {
            if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())
                manager.setExactAndAllowWhileIdle(0, at, pending)
            else manager.setAndAllowWhileIdle(0, at, pending)
        } catch (_: SecurityException) {
            manager.setAndAllowWhileIdle(0, at, pending)
        }
    }
}

class WidgetClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!WidgetClock.changed(intent.action)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemRefresh.update(context)
            } finally {
                pending.finish()
            }
        }
    }
}
