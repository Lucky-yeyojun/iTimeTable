package com.itimetable.lab.integration

import android.content.Context
import android.net.Uri
import com.itimetable.lab.R

object ReminderFeedback {
 fun cache(context:Context,settings:Map<String,String>){
  context.getSharedPreferences("reminder_feedback",0).edit()
   .putString("sound",settings["reminderSound"] ?: "apple")
   .putInt("strength",(settings["reminderStrength"]?.toIntOrNull() ?: 65).coerceIn(0,100)).apply()
 }
 fun strength(context:Context)=context.getSharedPreferences("reminder_feedback",0).getInt("strength",65).coerceIn(0,100)
 fun tone(context:Context):Uri {
  val selection=context.getSharedPreferences("reminder_feedback",0).getString("sound","apple")
  return when(selection){
   "system" -> android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
   "custom" -> java.io.File(context.filesDir,"reminder_custom_audio").takeIf {it.exists()}?.let {Uri.fromFile(it)} ?: builtin(context)
   else -> builtin(context)
  }
 }
 fun builtin(context:Context)=Uri.parse("android.resource://${context.packageName}/${R.raw.ios_tritone}")
 fun amplitude(percent:Int)=(percent.coerceIn(0,100)*255/100).coerceIn(0,255)
 fun timings(percent:Int):LongArray {val on=120L+percent.coerceIn(0,100)*4L;return longArrayOf(0,on,220,on,700)}
 fun amplitudes(percent:Int)=intArrayOf(0,amplitude(percent),0,amplitude(percent),0)
 fun notificationTone(context:Context)=tone(context).takeUnless {it.scheme=="file"} ?: builtin(context)
 fun channel(context:Context,mode:String):String {
  // A stable channel per mode preserves the user's own notification settings.
  val id="reminder_feedback_v3_$mode"
  if(android.os.Build.VERSION.SDK_INT>=26) context.getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(
   android.app.NotificationChannel(id,when(mode){"SILENT"->"静默提醒";"VIBRATE"->"震动提醒";else->"响铃与震动提醒"},if(mode=="SILENT")android.app.NotificationManager.IMPORTANCE_LOW else android.app.NotificationManager.IMPORTANCE_HIGH).apply {
    enableVibration(mode!="SILENT" && strength(context)>0)
    vibrationPattern=timings(strength(context))
    setSound(if(mode=="RING_VIBRATE")notificationTone(context) else null,android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build())
   })
  return id
 }
}
