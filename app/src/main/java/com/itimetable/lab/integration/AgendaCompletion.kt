package com.itimetable.lab.integration

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import com.itimetable.lab.LabApplication
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// SDK wall-clock alarm type 0 enables waking the device.
@android.annotation.SuppressLint("WrongConstant")
object AgendaCompletion {
    val changes = MutableStateFlow(0L)
    private val mutex=Mutex()
    private val handler=Handler(Looper.getMainLooper())
    private val tasks=mutableMapOf<Long,Runnable>()
    fun due(settings: Map<String,String>, id: Long)=settings["agendaDone.$id"]?.toLongOrNull()
    suspend fun toggle(context: Context,id: Long)=mutex.withLock {
        val repo=(context.applicationContext as LabApplication).repository
        if(repo.dao.agendaEvent(id)==null) return@withLock
        if(due(repo.settings(),id)!=null) repo.removeSetting("agendaDone.$id")
        else repo.setting("agendaDone.$id",(System.currentTimeMillis()+10000).toString())
        changes.value++
    }
    suspend fun reconcile(context: Context)=mutex.withLock {
        val repo=(context.applicationContext as LabApplication).repository
        val pending=repo.settings().filterKeys { it.startsWith("agendaDone.") }
        tasks.keys.toList().filter { "agendaDone.$it" !in pending }.forEach { id -> tasks.remove(id)?.let {handler.removeCallbacks(it)} }
        pending.forEach { (key,value) ->
            val id=key.substringAfter('.').toLongOrNull() ?: return@forEach
            val at=value.toLongOrNull() ?: return@forEach
            if(at<=System.currentTimeMillis()) {
                repo.dao.deleteAgendaEvent(id); repo.removeSetting(key);changes.value++
            } else {
                val intent=Intent(context,AgendaCompletionReceiver::class.java).setData(Uri.parse("itimetable://completion/$id")).putExtra("deleteDue",true)
                val pi=PendingIntent.getBroadcast(context,id.toInt(),intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val manager=context.getSystemService(AlarmManager::class.java)
                try { if(AgendaNotifications.exact(context)) manager.setExactAndAllowWhileIdle(0,at,pi)
                    else manager.setAndAllowWhileIdle(0,at,pi) } catch(_:SecurityException){manager.setAndAllowWhileIdle(0,at,pi)}
                tasks.remove(id)?.let {handler.removeCallbacks(it)}
                val task=Runnable {context.sendBroadcast(intent)}
                tasks[id]=task
                handler.postDelayed(task,(at-System.currentTimeMillis()).coerceAtLeast(1))
            }
        }
    }
}
class AgendaCompletionReceiver: BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val result=goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if(!intent.getBooleanExtra("deleteDue",false)) AgendaCompletion.toggle(context,intent.getLongExtra("eventId",-1))
                AgendaCompletion.reconcile(context);SystemRefresh.update(context)
            } finally {result.finish()}
        }
    }
}
