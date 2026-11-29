package com.itimetable.lab.ui

import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.lifecycle.lifecycleScope
import com.itimetable.lab.integration.*
import kotlinx.coroutines.*

internal fun MainActivity.showReminderFeedback(){
 val body=page("提醒声音与震感")
 body.section("所有提醒共用")
 val sound=data.settings["reminderSound"] ?: "apple"
 body.setting("提醒铃声","用于课程提醒和日程强提醒",when(sound){"system"->"系统闹钟铃声";"custom"->data.settings["reminderSoundName"] ?: "自选铃声";else->"苹果三全音"}) {
  select("提醒铃声",listOf("苹果原版三全音（默认）","系统闹钟铃声","从系统铃声中选择")) { choice ->
   if(choice<2) vm.change {setting("reminderSound",if(choice==0)"apple" else "system")}
   else reminderRingtonePicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT,true))
  }
 }
 val level=(data.settings["reminderStrength"]?.toIntOrNull() ?: 65).coerceIn(0,100)
 body.setting("提醒震感强度","0 为不震动；不支持振幅调节的机型使用节奏区分",if(level==0)"关闭" else "$level%") {number("提醒震感强度",level,0,100) {value->vm.change {setting("reminderStrength",value.toString())}}}
 body.setting("立即试听与试振","持续约 10 秒，可从通知停止") {
  if(!AgendaNotifications.allowed(this) && Build.VERSION.SDK_INT>=33) agendaNotificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
  else runCatching {androidx.core.content.ContextCompat.startForegroundService(this,Intent(this,AgendaAlarmService::class.java).setAction("TEST"))}.onFailure {error(it)}
 }
 body.addView(text("响铃仍受系统闹钟音量和勿扰设置控制。仅开启倒计时不会响铃或震动。",12f,0xff858992.toInt()).apply {setPadding(dp(16),dp(16),dp(16),dp(16))})
}

internal fun MainActivity.handlePickedReminderSound(intent:Intent?){
 @Suppress("DEPRECATION") val uri=intent?.getParcelableExtra<android.net.Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) ?: return
 lifecycleScope.launch {
  runCatching {
   val name=runCatching {RingtoneManager.getRingtone(this@handlePickedReminderSound,uri)?.getTitle(this@handlePickedReminderSound)}.getOrNull() ?: "自选铃声"
   withContext(Dispatchers.IO){
    val temporary=java.io.File(filesDir,"reminder-${java.util.UUID.randomUUID()}.tmp")
    try {
     contentResolver.openInputStream(uri).use {input->requireNotNull(input){"无法读取该铃声"};temporary.outputStream().use {output->val buffer=ByteArray(8192);var total=0;while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=10*1024*1024){"请选择小于 10 MB 的铃声"};output.write(buffer,0,n)};require(total>0){"铃声为空"}}}
     require(temporary.renameTo(java.io.File(filesDir,"reminder_custom_audio"))){"保存铃声失败"}
    } finally {temporary.delete()}
    vm.repository.setting("reminderSoundName",name);vm.repository.setting("reminderSound","custom")
    SystemRefresh.update(this@handlePickedReminderSound)
   }
   vm.reload()
  }.onFailure {error(it)}
 }
}
