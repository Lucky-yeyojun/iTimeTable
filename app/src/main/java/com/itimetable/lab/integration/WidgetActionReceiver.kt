package com.itimetable.lab.integration
import android.content.*
import com.itimetable.lab.ui.MainActivity
class WidgetActionReceiver:BroadcastReceiver(){
 override fun onReceive(context:Context,intent:Intent){
  if(intent.hasExtra("eventId")) context.sendBroadcast(Intent(context,AgendaCompletionReceiver::class.java).putExtra("eventId",intent.getLongExtra("eventId",-1)))
  else if(intent.hasExtra("agendaOpenId")) context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("agendaEventId",intent.getLongExtra("agendaOpenId",-1)))
  else context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("widgetTable",intent.getLongExtra("widgetTable",-1)))
 }
}
