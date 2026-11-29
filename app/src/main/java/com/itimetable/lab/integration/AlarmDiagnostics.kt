package com.itimetable.lab.integration
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import java.time.Instant
object AlarmDiagnostics {
 fun record(context:Context,stage:String){context.getSharedPreferences("alarm_health",0).edit().putString(if(stage.startsWith("已安排"))"schedule" else "last",stage).putString("at",Instant.now().toString()).apply()}
 fun summary(context:Context):String {
  val audio=context.getSystemService(AudioManager::class.java)
  val power=context.getSystemService(PowerManager::class.java)
  val scheduled=context.getSharedPreferences("alarm_health",0).getString("schedule","尚未安排")
  val last=context.getSharedPreferences("alarm_health",0).getString("last","尚无触发记录")
  return "通知：${if(AgendaNotifications.allowed(context))"允许" else "未允许"}\n精确闹钟：${if(AgendaNotifications.exact(context))"允许" else "未允许，可能延迟"}\n闹钟音量：${audio.getStreamVolume(AudioManager.STREAM_ALARM)} / ${audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)}\n后台电池限制：${if(power.isIgnoringBatteryOptimizations(context.packageName))"已豁免" else "请在系统中检查"}\n勿扰状态：${if(context.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter==android.app.NotificationManager.INTERRUPTION_FILTER_ALL)"关闭" else "请检查是否允许闹钟"}\n最近调度：$scheduled\n最近输出：$last"
 }
}
