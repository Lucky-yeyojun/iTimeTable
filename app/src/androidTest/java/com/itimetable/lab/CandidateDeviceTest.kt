package com.itimetable.lab

import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.Paint
import android.os.*
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import com.itimetable.lab.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Exercises the installed release through Android windows and real widget hosts. */
@RunWith(AndroidJUnit4::class)
@androidx.test.filters.SdkSuppress(minSdkVersion = 31)
class CandidateDeviceTest {
 private val instrument=InstrumentationRegistry.getInstrumentation()
 private val context=instrument.targetContext
 private val device=UiDevice.getInstance(instrument)
 private val repo get()=(context.applicationContext as LabApplication).repository
 private var previous=emptyMap<String,String>()
 private var table=0L
 private val events=mutableListOf<Long>()
 private var idle=0L
 private val keys=listOf("currentTable","theme","liquidGlass","reminderSound","reminderStrength",AgendaDayLayout.SHOW_COMPLETED,AgendaCompletionRules.MODE_KEY)
 private val evidence get()=File(context.getExternalFilesDir(null),"candidate-device").apply {mkdirs()}
 @Before fun setup()=runBlocking {
  idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=100
  repo.initialize()
  val checkpoint=File(context.cacheDir,"candidate-test-settings.json")
  if(checkpoint.exists()){
   val saved=repo.gson.fromJson<Map<String,String>>(checkpoint.readText(),object:com.google.gson.reflect.TypeToken<Map<String,String>>(){}.type)
   keys.forEach {key->saved[key]?.let {repo.setting(key,it)} ?: repo.removeSetting(key)}
   repo.dao.tables().filter {it.name=="候选版自动测试"}.forEach {repo.dao.deleteTable(it.id);repo.removeSetting("appearanceBefore140.${it.id}")}
  } else {
   // Recover a fixture left by an interrupted run before checkpoints were added.
   val current=repo.settings()["currentTable"]?.toLongOrNull()
   if(repo.dao.table(current ?: -1)?.name=="候选版自动测试"){
    val originals=repo.dao.tables().filter {it.name=="导入的课表"}
    require(originals.size==1){"Restore the selected timetable before continuing tests"}
    repo.setting("currentTable",originals.single().id.toString())
    repo.dao.tables().filter {it.name=="候选版自动测试"}.forEach {repo.dao.deleteTable(it.id);repo.removeSetting("appearanceBefore140.${it.id}")}
   }
  }
  previous=repo.settings();checkpoint.writeText(repo.gson.toJson(previous))
  table=repo.dao.insert(Table(name="候选版自动测试",startDate=Rules.monday(LocalDate.now()).toString()))
  repo.setting("currentTable",table.toString());repo.setting("theme","浅色");repo.setting("liquidGlass","true")
 }
 @After fun cleanup()=runBlocking {
  events.forEach {repo.dao.deleteAgendaEvent(it);repo.removeSetting("agendaDone.$it")}
  repo.dao.deleteTable(table);repo.removeSetting("appearanceBefore140.$table")
  keys.forEach {key->previous[key]?.let {repo.setting(key,it)} ?: repo.removeSetting(key)}
  File(context.cacheDir,"candidate-test-settings.json").delete()
  ReminderFeedback.cache(context,repo.settings())
  SystemRefresh.update(context)
  instrument.uiAutomation.dropShellPermissionIdentity();Configurator.getInstance().waitForIdleTimeout=idle
 }
 private fun await(label:String,timeout:Long=10000,check:()->Boolean){val until=SystemClock.uptimeMillis()+timeout;while(!check()&&SystemClock.uptimeMillis()<until)SystemClock.sleep(70);assertTrue(label,check())}
 private fun all(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap {all(view.getChildAt(it))} else emptyList()
 private fun windows()=WindowInspector.getGlobalWindowViews().flatMap {all(it)}
 private fun sheet()=windows().last {it.isShown&&it.id==com.google.android.material.R.id.design_bottom_sheet}
 private fun shot(name:String){SystemClock.sleep(200);assertTrue(device.takeScreenshot(File(evidence,"$name.png")))}
 private fun home(s:ActivityScenario<MainActivity>){assertNotNull(device.wait(Until.findObject(By.desc("课表导航")),12000));s.onActivity {it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}}
 private fun host(cls:Class<*>,block:(Int,ActivityScenario<MainActivity>)->Unit){
  val manager=AppWidgetManager.getInstance(context);val host=AppWidgetHost(context,20261129);val id=host.allocateAppWidgetId()
  try {
   instrument.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
   try {assertTrue("Widget binding",manager.bindAppWidgetIdIfAllowed(id,ComponentName(context,cls)))} finally {instrument.uiAutomation.dropShellPermissionIdentity()}
   runBlocking {SystemRefresh.update(context)}
   ActivityScenario.launch(MainActivity::class.java).use {s->
    home(s);s.onActivity {a->a.setContentView(host.createView(a,id,manager.getAppWidgetInfo(id)));host.startListening()}
    runBlocking {SystemRefresh.update(context)};block(id,s)
   }
  } finally {host.stopListening();host.deleteAppWidgetId(id)}
 }
 private fun event(title:String):Long=runBlocking {repo.saveAgenda(AgendaRules.newDraft(LocalDate.now()).apply {this.title=title;startTime="09:30";endTime="10:30"}).also {events+=it}}
 @Test fun fourPickerEntriesHavePreviews(){
  val providers=AppWidgetManager.getInstance(context).installedProviders.filter {it.provider.packageName==context.packageName}
  assertEquals(4,providers.size)
  assertEquals(WidgetCatalog.choices.map {it.provider.name}.toSet(),providers.map {it.provider.className}.toSet())
  providers.forEach {assertTrue(it.previewImage!=0);assertTrue(it.previewLayout!=0);assertTrue(it.resizeMode and AppWidgetProviderInfo.RESIZE_BOTH==AppWidgetProviderInfo.RESIZE_BOTH)}
 }
 @Test fun agendaConfigurationHasPreviewAndNoTableSpinner(){
  host(AgendaDayWidget::class.java){id,_->
   ActivityScenario.launch<WidgetConfigActivity>(Intent(context,WidgetConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id)).use {s->
    assertNotNull(device.wait(Until.findObject(By.text("今日日程")),10000))
    s.onActivity {a->val nodes=all(a.window.decorView);assertTrue(nodes.none {it is Spinner});assertTrue(nodes.filterIsInstance<ImageView>().any {it.contentDescription=="今日日程示例预览"})}
    shot("01-agenda-configuration")
   }
  }
 }
 @Test fun nativeAgendaRowRendersChecksAndDisappears(){
  runBlocking { repo.setting(AgendaCompletionRules.MODE_KEY, AgendaCompletionRules.AUTO); repo.setting(AgendaDayLayout.SHOW_COMPLETED, "true") }
  val id=event("组件完成验收")
  host(AgendaDayWidget::class.java){_,s->
   assertNotNull(device.wait(Until.findObject(By.text("组件完成验收")),15000));shot("02-widget-before")
   device.findObject(By.desc("完成：组件完成验收")).click()
   await("Completion persisted"){runBlocking {repo.dao.agendaCompletions().any { it.eventId == id && it.deleteAt > 0 }}}
   assertNotNull(device.wait(Until.findObject(By.desc("撤销完成：组件完成验收")),4000))
   s.onActivity {a->val titles=all(a.window.decorView).filterIsInstance<TextView>().filter {it.text.toString()=="组件完成验收"};assertTrue(titles.any {it.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG!=0})}
   shot("03-widget-checked")
   await("Completed agenda removed after deadline",15000){runBlocking {repo.dao.agendaEvent(id)==null}}
   assertTrue(device.wait(Until.gone(By.text("组件完成验收")),5000));shot("04-widget-removed")
  }
 }
 @Test fun widgetResizesWithoutInflationErrorsAndCollapsesFooter(){
  event("尺寸适配验收")
  host(AgendaDayWidget::class.java){_,scenario->
   for((width,height) in listOf(320 to 360,160 to 120)){
    scenario.onActivity {a->
     val hostView=all(a.window.decorView).filterIsInstance<AppWidgetHostView>().first()
     hostView.layoutParams=hostView.layoutParams.apply {this.width=a.dp(width);this.height=a.dp(height)}
     hostView.updateAppWidgetSize(Bundle(),width,height,width,height)
    }
    SystemClock.sleep(700)
    assertNotNull(device.wait(Until.findObject(By.desc("在桌面添加日程")),5000))
    scenario.onActivity {a->
     val nodes=all(a.window.decorView)
     assertTrue(all(nodes.first {it.id==R.id.widget_root}).none {it.javaClass.name.startsWith("androidx.appcompat.widget")})
     val plus=nodes.first {it.id==R.id.widget_add} as FrameLayout
     val plusImage=nodes.first {it.id==R.id.widget_add_icon} as ImageView
     assertEquals(plus.width/2f,plusImage.x+plusImage.width/2f,1f)
     assertEquals(plus.height/2f,plusImage.y+plusImage.height/2f,1f)
     assertTrue(nodes.none {it.id==R.id.widget_footer})
     assertTrue(nodes.first {it.id==R.id.widget_day_today}.isShown)
    }
    shot("widget-size-${width}x$height")
   }
  }
 }
 @Test fun widgetPlusUsesQuickEditorAndLegacyScheduleIntentStillWorks(){
  host(AgendaDayWidget::class.java){_,scenario->
   lateinit var launchIntent:Intent
   scenario.onActivity {launchIntent=Intent(it.intent)}
   assertNotNull(device.wait(Until.findObject(By.desc("在桌面添加日程")),8000));device.findObject(By.desc("在桌面添加日程")).click()
   assertNotNull(device.wait(Until.findObject(By.text("添加日程")),7000))
   instrument.runOnMainSync {
    val quick=androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<QuickAgendaActivity>().single()
    assertTrue(all(quick.window.decorView).filterIsInstance<EditText>().any {it.contentDescription=="日程名称"})
    quick.finishAndRemoveTask()
   }
   scenario.onActivity {assertNotEquals("agendaEditor",it.screen)};shot("05-widget-add-agenda")
   // ActivityScenario matches lifecycle callbacks against the original Intent.
   // Restore its tracking identity after asserting the actual widget navigation.
   scenario.onActivity {it.agendaSheet?.dismiss();it.intent=launchIntent}
  }
  context.startActivity(Intent(context,MainActivity::class.java).setAction("add_schedule").setData(android.net.Uri.parse("itimetablelab://add_schedule/test")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  assertNotNull(device.wait(Until.findObject(By.text("添加日程")),10000))
  instrument.runOnMainSync {
   val activity=androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<MainActivity>().last()
   assertEquals("agendaEditor",activity.screen);activity.agendaSheet?.dismiss();activity.finish()
  }
  instrument.waitForIdleSync()
 }
 @Test fun cleanAgendaScrollThenStrongPullClosesWithoutConfirmation(){
  ActivityScenario.launch(MainActivity::class.java).use {s->
   home(s);s.onActivity {it.newAgenda()};assertNotNull(device.wait(Until.findObject(By.text("添加日程")),7000))
   var bounds=android.graphics.Rect();var scroll:ScrollView?=null;var y=0f
   s.onActivity {val card=sheet();card.getGlobalVisibleRect(bounds);y=card.y;scroll=all(card).filterIsInstance<ScrollView>().first();scroll!!.scrollTo(0,scroll!!.getChildAt(0).height)}
   SystemClock.sleep(200)
   var before=0;s.onActivity {before=scroll!!.scrollY};assertTrue(before>0)
   device.swipe(bounds.centerX(),bounds.centerY(),bounds.centerX(),bounds.centerY()+context.resources.displayMetrics.density.times(130).toInt(),25)
   s.onActivity {assertTrue("Content must scroll toward top",scroll!!.scrollY<before);assertEquals(y,sheet().y,1f);scroll!!.scrollTo(0,0)}
   instrument.waitForIdleSync()
   // Use the current card position after scrolling and the opening transition.
   s.onActivity {sheet().getGlobalVisibleRect(bounds)}
   device.swipe(bounds.centerX(),bounds.top+80,bounds.centerX(),bounds.bottom-80,65)
   // The empty agenda also has an Add button; identify the dialog by its close control.
   val closed=device.wait(Until.gone(By.desc("关闭添加日程")),5000)
   if(!closed){shot("06-clean-pull-failed");device.dumpWindowHierarchy(File(evidence,"06-clean-pull-failed.xml"))}
   assertTrue(closed);assertNull(device.findObject(By.text("放弃本次编辑？")));shot("06-clean-pull-closed")
  }
 }
 @Test fun editedAgendaStrongPullConfirmsAndCloseIconIsCentered(){
  ActivityScenario.launch(MainActivity::class.java).use {scenario->
   home(scenario);scenario.onActivity {it.newAgenda()}
   assertNotNull(device.wait(Until.findObject(By.text("添加日程")),7000))
   device.findObject(By.desc("日程名称")).text="下拉保护验收"
   scenario.onActivity {a->a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(sheet().windowToken,0)}
   SystemClock.sleep(300)
   val bounds=android.graphics.Rect()
   scenario.onActivity {
    sheet().getGlobalVisibleRect(bounds)
    val close=all(sheet()).filterIsInstance<FrameLayout>().first {it.contentDescription=="关闭添加日程"}
    val image=close.getChildAt(0) as ImageView
    assertEquals(close.width/2f,image.x+image.width/2f,1f)
    assertEquals(close.height/2f,image.y+image.height/2f,1f)
    assertNotNull(image.drawable)
   }
   device.swipe(bounds.centerX(),bounds.top+80,bounds.centerX(),bounds.bottom-80,65)
   assertNotNull(device.wait(Until.findObject(By.text("放弃本次编辑？")),5000));shot("06-edited-pull-confirmation")
   device.findObject(By.text("继续编辑")).click()
   assertNotNull(device.wait(Until.findObject(By.text("下拉保护验收")),4000))
  }
 }
 @Test fun dirtyDraftSurvivesRecreationAndCloseCanBeCancelled(){
  ActivityScenario.launch(MainActivity::class.java).use {s->
   home(s);s.onActivity {it.newAgenda()};assertNotNull(device.wait(Until.findObject(By.text("添加日程")),7000))
   device.wait(Until.findObject(By.desc("日程名称")),7000)!!.text="未保存的临时日程";device.pressBack();s.recreate()
   assertNotNull(device.wait(Until.findObject(By.text("未保存的临时日程")),10000))
   device.findObject(By.desc("关闭添加日程")).click();assertNotNull(device.wait(Until.findObject(By.text("放弃本次编辑？")),3000));device.findObject(By.text("继续编辑")).click()
   assertNotNull(device.wait(Until.findObject(By.text("未保存的临时日程")),3000));shot("07-preserved-draft")
  }
 }
 @Test fun sharedSoundEngineStartsAndStopsWithoutSavingAgenda()=runBlocking {
  Assume.assumeTrue("Notifications must be allowed",AgendaNotifications.allowed(context))
  val activity=ActivityScenario.launch(MainActivity::class.java)
  home(activity)
  val count=repo.dao.agendaEvents().size
  repo.setting("reminderSound","apple");repo.setting("reminderStrength","65");ReminderFeedback.cache(context,repo.settings())
  try {
   androidx.core.content.ContextCompat.startForegroundService(context,Intent(context,AgendaAlarmService::class.java).setAction("TEST"))
   await("Apple sound engine started: "+AlarmDiagnostics.summary(context)){AgendaAlarmService.state.value.ringing}
   assertEquals(1,AgendaAlarmService.state.value.count)
   val active=context.getSystemService(NotificationManager::class.java).activeNotifications.first {it.id==AgendaNotifications.ACTIVE_ID}
   assertTrue(active.notification.actions.any {it.title.toString()=="停止提醒"})
   assertEquals(count,repo.dao.agendaEvents().size)
  } finally {context.startService(Intent(context,AgendaAlarmService::class.java).setAction("STOP"));await("Sound stopped"){AgendaAlarmService.state.value.count==0};activity.close()}
 }
 @Test fun reminderCanAcquireFocusAfterAppGoesToBackground()=runBlocking {
  Assume.assumeTrue(AgendaNotifications.allowed(context))
  ActivityScenario.launch(MainActivity::class.java).use {activity->
   home(activity);device.pressHome();SystemClock.sleep(350)
   repo.setting("reminderSound","apple");repo.setting("reminderStrength","65");ReminderFeedback.cache(context,repo.settings())
   try {
    androidx.core.content.ContextCompat.startForegroundService(context,Intent(context,AgendaAlarmService::class.java).setAction("TEST"))
    await("Background reminder must play"){AgendaAlarmService.state.value.ringing}
    assertEquals(1,AgendaAlarmService.state.value.count)
   } finally {context.startService(Intent(context,AgendaAlarmService::class.java).setAction("STOP"));await("Background reminder stopped"){AgendaAlarmService.state.value.count==0}}
  }
 }
 @Test fun restoredImportWorksOnDeviceAndRejectsInvalidReplacement()=runBlocking {
  val tableRecord=repo.dao.table(table)!!
  val csv=instrument.context.assets.open("template.csv").bufferedReader().use {it.readText()}
  val parsed=Transfer.readCsv(csv);assertTrue(parsed.courses.isNotEmpty());repo.importSchedule(parsed,tableRecord,true)
  val previous=repo.dao.courses(table)
  assertTrue(runCatching {repo.importSchedule(ParsedSchedule(courses=listOf(CourseDraft("无效测试",meetings=mutableListOf(Meeting(startNode=999))))),tableRecord,true)}.isFailure)
  assertEquals(previous,repo.dao.courses(table))
 }
}
