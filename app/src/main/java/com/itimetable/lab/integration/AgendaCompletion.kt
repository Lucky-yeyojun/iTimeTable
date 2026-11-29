package com.itimetable.lab.integration

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import com.itimetable.lab.LabApplication
import com.itimetable.lab.data.AgendaCompletionRecord
import com.itimetable.lab.domain.*
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@android.annotation.SuppressLint("WrongConstant")
object AgendaCompletion {
    val changes = MutableStateFlow(0L)
    private val mutex = Mutex()
    private val handler = Handler(Looper.getMainLooper())

    private data class Task(val at: Long, val run: Runnable, val pending: PendingIntent)

    private val tasks = java.util.concurrent.ConcurrentHashMap<String, Task>()
    private var lastDay: LocalDate? = null

    suspend fun toggle(
        context: Context,
        id: Long,
        date: LocalDate? = null,
    ): AgendaCompletionRecord? =
        mutex.withLock {
            val repo = (context.applicationContext as LabApplication).repository
            repo.initialize()
            val event = repo.dao.agendaEvent(id) ?: return@withLock null
            val anchor =
                date
                    ?: AgendaRules.onDate(event.details, LocalDate.now(), ZoneId.systemDefault())
                        .firstOrNull()
                        ?.start
                        ?.toLocalDate()
                    ?: return@withLock null
            val old = repo.dao.agendaCompletion(id, anchor.toString())
            if (old?.hidden == true) return@withLock old
            val record = repo.setAgendaCompleted(id, anchor, old == null)
            changes.value++
            record
        }

    suspend fun undo(context: Context, id: Long, date: LocalDate) =
        mutex.withLock {
            (context.applicationContext as LabApplication)
                .repository
                .setAgendaCompleted(id, date, false)
            changes.value++
        }

    suspend fun reconcile(context: Context) =
        mutex.withLock {
            val repo = (context.applicationContext as LabApplication).repository
            repo.initialize()
            val now = Instant.now()
            val today = LocalDate.now()
            val removed = repo.cleanupAgenda(now)
            if (removed > 0 || lastDay != today) {
                lastDay = today
                changes.value++
            }
            val pending =
                repo.dao
                    .agendaCompletions()
                    .filter { !it.hidden && it.deleteAt > now.toEpochMilli() }
                    .associate { "${it.eventId}/${it.occurrenceDate}" to it.deleteAt }
                    .toMutableMap()
            pending["midnight"] =
                AgendaCompletionRules.nextCleanup(now, ZoneId.systemDefault()).toEpochMilli()
            val manager = context.getSystemService(AlarmManager::class.java)
            tasks.keys
                .toList()
                .filter { it !in pending || tasks[it]?.at != pending[it] }
                .forEach { key ->
                    tasks.remove(key)?.let {
                        handler.removeCallbacks(it.run)
                        manager.cancel(it.pending)
                        it.pending.cancel()
                    }
                }
            pending.forEach { (key, at) ->
                if (tasks[key]?.at == at) return@forEach
                val intent =
                    Intent(context, AgendaCompletionReceiver::class.java)
                        .setData(Uri.parse("itimetable://completion/$key"))
                        .putExtra("deleteDue", true)
                val pi =
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                try {
                    if (key != "midnight" && AgendaNotifications.exact(context))
                        manager.setExactAndAllowWhileIdle(0, at, pi)
                    else manager.setAndAllowWhileIdle(0, at, pi)
                } catch (_: SecurityException) {
                    manager.setAndAllowWhileIdle(0, at, pi)
                }
                val task = Runnable {
                    tasks[key]?.takeIf { it.at == at }?.let { tasks.remove(key, it) }
                    context.sendBroadcast(intent)
                }
                tasks[key] = Task(at, task, pi)
                handler.postDelayed(task, (at - System.currentTimeMillis()).coerceAtLeast(1))
            }
            removed > 0
        }
}

class AgendaCompletionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (!intent.getBooleanExtra("deleteDue", false))
                    AgendaCompletion.toggle(
                        context,
                        intent.getLongExtra("eventId", -1),
                        intent.getStringExtra("occurrenceDate")?.let {
                            runCatching { LocalDate.parse(it) }.getOrNull()
                        },
                    )
                SystemRefresh.update(context)
            } finally {
                result.finish()
            }
        }
    }
}
