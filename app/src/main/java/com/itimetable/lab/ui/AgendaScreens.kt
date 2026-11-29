package com.itimetable.lab.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.R
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

internal fun MainActivity.newAgenda() {
    agendaEditingId = 0
    agendaDraft = AgendaRules.newDraft(agendaDate).apply { tagId = data.agendaTags.firstOrNull()?.id }
    navigate("agendaEditor")
}

internal fun MainActivity.showAgenda() {
    val body = page("日程", "今天") { agendaDate = LocalDate.now(); render() }
    val dateRow = row().apply { setPadding(dp(5), dp(8), dp(5), dp(18)) }
    dateRow.addView(datePill(agendaDate, "日程日期选择") { agendaDate = it; render() }, LinearLayout.LayoutParams(0, dp(44), 1f))
    for (delta in listOf(-1L, 1L)) dateRow.addView(text(if (delta < 0) "‹" else "›", 30f, IOS_ACCENT).apply {
        gravity = Gravity.CENTER; contentDescription = if (delta < 0) "前一天" else "后一天"
        setOnClickListener { agendaDate = agendaDate.plusDays(delta); render() }
    }, LinearLayout.LayoutParams(dp(43), dp(44)))
    body.addView(dateRow)
    body.addView(text("勾选完成后 10 秒删除；期间可再次点击取消。重复日程会删除整个系列。",11f,0xff858992.toInt()).apply {setPadding(dp(6),0,dp(6),dp(12))})
    if (AgendaAlarmService.state.value.count > 0) {
        body.addView(button("停止当前日程提醒") { startService(Intent(this, AgendaAlarmService::class.java).setAction("STOP")) },
            LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(14) })
    }
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val countdown = data.agendaEvents.mapNotNull { e ->
        if (!e.details.countdownEnabled) null else AgendaRules.countdown(e.details, now, zone)?.takeIf { AgendaRules.countdownVisible(e.details, it, now) }?.let { e to it }
    }.minByOrNull { it.second.start }
    if (countdown != null) {
        val (event, occurrence) = countdown
        val banner = row().apply { setPadding(dp(16), dp(12), dp(16), dp(12)); background = rounded(if (darkTheme()) 0xff30394f.toInt() else 0xffeaf0ff.toInt(), dp(23).toFloat()) }
        banner.addView(text(event.details.title, 15f, ink(0xff25334c.toInt()), true), LinearLayout.LayoutParams(0, -2, 1f))
        val clock = Chronometer(this).apply {
            textSize = 14f; setTextColor(IOS_ACCENT)
            base = SystemClock.elapsedRealtime() + occurrence.start.toInstant().toEpochMilli() - System.currentTimeMillis()
            if (Build.VERSION.SDK_INT >= 24) isCountDown = now < occurrence.start.toInstant()
            format = if (now < occurrence.start.toInstant()) "%s 后开始" else "已开始 %s"
            setOnChronometerTickListener {
                if (Instant.now() >= occurrence.start.toInstant().plusSeconds(event.details.countdownAfterMinutes * 60L)) { stop(); if (screen == "agenda") render() }
                else if (Build.VERSION.SDK_INT >= 24 && isCountDown && Instant.now() >= occurrence.start.toInstant()) { isCountDown = false; format = "已开始 %s" }
            }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { start() }
                override fun onViewDetachedFromWindow(v: View) { stop() }
            })
        }
        banner.addView(clock)
        banner.setOnClickListener { agendaDate = occurrence.start.toLocalDate(); render() }
        body.addView(banner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
    }
    data class Entry(val start: LocalTime, val allDay: Boolean, val title: String, val end: String, val location: String,
        val color: Int, val label: String, val event: AgendaEvent? = null, val course: FullCourse? = null)
    val entries = mutableListOf<Entry>()
    data.agendaEvents.forEach { event ->
        AgendaRules.onDate(event.details, agendaDate, zone).forEach { occurrence ->
            val tag = data.agendaTags.firstOrNull { it.id == event.details.tagId }
            val color = runCatching { Color.parseColor(tag?.color ?: "#3760E8") }.getOrDefault(IOS_ACCENT)
            entries.add(Entry(occurrence.start.toLocalTime(), event.details.allDay, event.details.title,
                if (occurrence.end.toLocalDate() != agendaDate) "至 " + occurrence.end.format(DateTimeFormatter.ofPattern("M/d HH:mm")) else occurrence.end.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
                event.details.location, color, tag?.name ?: "其他", event))
        }
    }
    val week = Rules.week(data.table.startDate, agendaDate)
    data.courses.forEach { course -> course.sessions.filter { it.meeting.day == agendaDate.dayOfWeek.value && Rules.active(it.meeting, week) }.forEach { session ->
        val m = session.meeting
        val start = runCatching { LocalTime.parse(if (m.ownTime) m.startTime else data.times.getOrNull(m.startNode - 1)?.first.orEmpty()) }.getOrNull()
        val end = if (m.ownTime) m.endTime else data.times.getOrNull(m.startNode + m.step - 2)?.second.orEmpty()
        entries.add(Entry(start ?: LocalTime.MAX, false, course.course.name, end.ifBlank { "时间未设置" }, m.room,
            runCatching { Color.parseColor(course.course.color) }.getOrDefault(IOS_ACCENT), "课程", course = course))
    } }
    if (entries.isEmpty()) {
        body.addView(text(if (agendaDate == LocalDate.now()) "今日暂无日程或课程" else "这一天暂无日程或课程", 15f, 0xff858992.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(dp(8), dp(65), dp(8), dp(24))
        }, LinearLayout.LayoutParams(-1, -2))
        body.addView(button("添加日程") { newAgenda() }, LinearLayout.LayoutParams(-1, dp(48)))
    }
    entries.sortedWith(compareByDescending<Entry> { it.allDay }.thenBy { it.start }).forEach { entry ->
        val card = row().apply {
            setPadding(dp(16), dp(17), dp(16), dp(17))
            background = rounded(if (darkTheme()) 0xff25262d.toInt() else Color.WHITE, dp(24).toFloat())
            contentDescription = "${entry.label} ${entry.title}"
            setOnClickListener {
                if (entry.event != null) showAgendaDetail(entry.event)
                else entry.course?.let { showCourseSheet(it, it.sessions.firstOrNull { s -> s.meeting.day == agendaDate.dayOfWeek.value && Rules.active(s.meeting, week) }?.meeting) }
            }
        }
        val time = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        time.addView(text(if (entry.allDay) "全天" else if (entry.start == LocalTime.MAX) "待定" else entry.start.format(DateTimeFormatter.ofPattern("HH:mm")), 13f, ink(0xff202128.toInt())))
        if (!entry.allDay) time.addView(text(entry.end, 11f, 0xff8b8d96.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(7), 0, 0) })
        card.addView(time, LinearLayout.LayoutParams(dp(61), -2))
        card.addView(View(this).apply { background = rounded(entry.color, dp(2).toFloat()) }, LinearLayout.LayoutParams(dp(4), dp(46)).apply { marginEnd = dp(12) })
        card.addView(column().apply {
            addView(text(entry.title, 17f, ink(0xff202128.toInt()), true))
            if (entry.location.isNotBlank()) addView(text(entry.location, 12f, 0xff858992.toInt()).apply { setPadding(0, dp(7), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val completion=entry.event?.let { AgendaCompletion.due(data.settings,it.id) }
        if(completion!=null) (card.getChildAt(2) as? LinearLayout)?.let { group -> (group.getChildAt(0) as? TextView)?.apply {paintFlags=paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG;alpha=.5f} }
        entry.event?.let { event -> card.addView(text(if(completion==null) "○" else "✓",24f,IOS_ACCENT).apply {gravity=Gravity.CENTER;contentDescription="完成日程 ${event.details.title}";setOnClickListener { lifecycleScope.launch { AgendaCompletion.toggle(this@showAgenda,event.id);SystemRefresh.update(this@showAgenda);vm.reload() } } },LinearLayout.LayoutParams(dp(44),dp(48))) }
        card.addView(text(entry.label, 11f, entry.color).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(5), dp(8), dp(5)); maxWidth = dp(78)
            background = rounded((entry.color and 0xffffff) or 0x18000000, dp(8).toFloat())
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(7) })
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }
}

internal fun MainActivity.showAgendaDetail(event: AgendaEvent) {
    val (sheet, body) = iosSheet("日程详情")
    val d = event.details
    val content = column()
    val occurrence = AgendaRules.onDate(d, agendaDate, ZoneId.systemDefault()).firstOrNull()
    val start = occurrence?.start?.toLocalDate()?.toString() ?: d.startDate
    val end = occurrence?.end?.let { if (d.allDay) it.toLocalDate().minusDays(1) else it.toLocalDate() }?.toString() ?: d.endDate
    content.addView(text(d.title, 22f, ink(0xff202128.toInt()), true).apply { setPadding(dp(12), dp(14), dp(12), dp(12)) })
    content.setting("时间", value = if (d.allDay) "$start · 全天" else "$start ${d.startTime}")
    content.setting("结束", value = if (d.allDay) end else "$end ${d.endTime}")
    if (d.location.isNotBlank()) content.setting("位置", value = d.location)
    content.setting("重复", value = AgendaRules.repeats[d.repeat].orEmpty())
    content.setting("震动闹钟 / 强提醒", value = if (d.alarmEnabled) "${d.alarmAdvanceMinutes} 分钟 · ${AgendaRules.modes[d.alarmMode]}" else "关闭")
    if (d.note.isNotBlank()) content.addView(text(d.note, 14f, 0xff626777.toInt()).apply { setPadding(dp(16), dp(18), dp(16), dp(12)); setTextIsSelectable(true) })
    body.addCappedAgendaContent(content)
    body.sheetSave(this) {
        sheet.dismiss(); agendaDraft = d.copy(); agendaEditingId = event.id; navigate("agendaEditor")
    }
    (body.getChildAt(body.childCount - 1) as TextView).text = tr("修改日程")
    sheet.present()
}

internal fun MainActivity.pickAgendaMinutes(title: String, value: Int, chosen: (Int) -> Unit) {
    val (sheet, body) = iosSheet(title, wheelContent = true)
    val wheel = IosWheel(this, title, 0, 1440, value, WheelSheetTouchGate(sheet.behavior)) { "$it 分钟" }
    body.addView(wheel, LinearLayout.LayoutParams(-1, dp(240)))
    body.sheetSave(this) { chosen(wheel.value); sheet.dismiss() }
    sheet.present()
}

internal fun MainActivity.showAgendaPermissions() {
    val (sheet, body) = iosSheet("日程提醒权限")
    val notice = body.setting("通知权限", value = " ") {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            agendaNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
            .onFailure { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }
    val exact = body.setting("精确闹钟", "允许后可按设定时间触发强提醒", " ") {
        if (Build.VERSION.SDK_INT >= 31) runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }.onFailure { error(it) }
    }
    body.setting("立即测试响铃与震动", "持续约 10 秒，可从通知中停止") {
        if(!AgendaNotifications.allowed(this)){ if(Build.VERSION.SDK_INT>=33) agendaNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) } else runCatching { androidx.core.content.ContextCompat.startForegroundService(this,Intent(this,AgendaAlarmService::class.java).setAction("TEST")) }.onFailure {error(it)}
    }
    body.setting("查看提醒状态") { message("提醒状态",AlarmDiagnostics.summary(this)) }
    body.setting("电池与后台运行", "检查系统的自启动、后台运行与省电设置") {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
    body.addView(text("不同品牌的后台策略可能影响提醒，请保留通知和后台运行权限。vivo / iQOO 请在系统设置搜索自启动与后台耗电管理，并检查闹钟音量。", 12f, 0xff858992.toInt()).apply { setPadding(dp(14), dp(18), dp(14), dp(12)) })
    val previousRefresh = agendaPermissionRefresh
    val refresh: () -> Unit = {
        previousRefresh?.invoke()
        (notice.getChildAt(1) as TextView).text = if (AgendaNotifications.allowed(this)) "已允许" else "未允许"
        (exact.getChildAt(1) as TextView).text = if (AgendaNotifications.exact(this)) "已允许" else "未允许"
    }
    agendaPermissionRefresh = refresh; refresh()
    sheet.setOnDismissListener { if (agendaPermissionRefresh === refresh) agendaPermissionRefresh = previousRefresh }
    sheet.present()
}

private fun LinearLayout.addCappedAgendaContent(content: View) {
    val owner = context as MainActivity
    val width = (resources.displayMetrics.widthPixels - owner.dp(36)).coerceAtLeast(owner.dp(180))
    content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    val maximum = (resources.displayMetrics.heightPixels - owner.systemBarInsets.top - owner.systemBarInsets.bottom - owner.dp(220)).coerceAtLeast(owner.dp(140))
    addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(content) }, LinearLayout.LayoutParams(-1, minOf(content.measuredHeight, maximum)))
}

internal fun MainActivity.chooseAgendaTag(selected: Long?, chosen: (AgendaTag) -> Unit) {
    val (sheet, body) = iosSheet("标签")
    val choices = column()
    data.agendaTags.forEach { tag ->
        val row = choices.setting(tag.name, value = if (tag.id == selected) "✓" else "") { chosen(tag); sheet.dismiss() }
        row.addView(View(this).apply { background = rounded(Color.parseColor(tag.color), dp(6).toFloat()) }, 0,
            LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(12) })
        row.setOnLongClickListener { sheet.dismiss(); editAgendaTag(tag, chosen); true }
    }
    body.addCappedAgendaContent(choices)
    body.setting("＋ 新增标签") { sheet.dismiss(); editAgendaTag(null, chosen) }
    sheet.present()
}

private fun MainActivity.editAgendaTag(tag: AgendaTag?, chosen: (AgendaTag) -> Unit) {
    val (sheet, body) = iosSheet(if (tag == null) "新增标签" else "修改标签")
    val (outer, name) = input("标签名称", tag?.name.orEmpty())
    name.filters = arrayOf(android.text.InputFilter.LengthFilter(30))
    name.contentDescription = "标签名称"
    body.addView(outer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
    var color = Color.parseColor(tag?.color ?: "#3760E8")
    body.colorSetting("标签颜色", color) { color = it }
    body.sheetSave(this) {
        lifecycleScope.launch {
            runCatching { vm.repository.saveAgendaTag(name.text.toString(), "#%06X".format(color and 0xffffff), tag?.id ?: 0) }
                .onSuccess { id -> chosen(AgendaTag(id, name.text.toString().trim(), "#%06X".format(color and 0xffffff))); sheet.dismiss(); vm.reload() }
                .onFailure { error(it) }
        }
    }
    sheet.present()
}

internal fun MainActivity.showAgendaEditor() {
    showAgenda()
    if (agendaSheet?.isShowing == true) return
    val d = agendaDraft
    val (sheet, body) = iosSheet(if (agendaEditingId == 0L) "添加日程" else "修改日程")
    agendaSheet = sheet
    val originalDraft=agendaDraftBaseline ?: vm.repository.gson.toJson(d).also {agendaDraftBaseline=it}
    (sheet as? GuardedBottomSheetDialog)?.hasUnsavedChanges={vm.repository.gson.toJson(d)!=originalDraft}
    body.setBackgroundColor(pageColor())
    val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = false; contentDescription = "日程表单滚动" }
    val form = column().apply { setPadding(0, dp(12), 0, dp(20)) }
    scroll.addView(form)
    body.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    val save = text("保存", 16f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = rounded(IOS_ACCENT, dp(24).toFloat()); contentDescription = "保存日程" }
    body.addView(save, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
    var saving = false
    fun saveState() { save.isEnabled = d.title.isNotBlank() && !saving; save.alpha = if (save.isEnabled) 1f else .4f }
    var pickedTag = data.agendaTags.firstOrNull { it.id == d.tagId }
    fun tagText(tag: AgendaTag?): CharSequence = SpannableString("● " + (tag?.name ?: "其他")).apply {
        setSpan(ForegroundColorSpan(Color.parseColor(tag?.color ?: "#3760E8")), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    lateinit var bind: () -> Unit
    bind = {
        val oldY = scroll.scrollY
        form.removeAllViews()
        val name = form.setting("").apply { removeAllViews() }
        name.addView(EditText(this).apply {
            contentDescription = "日程名称"; hint = tr("输入日程名称"); textSize = 19f; setTextColor(ink(0xff202128.toInt())); background = null
            setSingleLine(); filters = arrayOf(android.text.InputFilter.LengthFilter(200)); setText(d.title)
            doAfterTextChanged { d.title = it.toString(); saveState() }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        fun field(title: String, icon: Int, value: String, action: (TextView) -> Unit): TextView {
            lateinit var label: TextView
            val row = form.insetEntry(title, icon, value.ifBlank { "选填" }) { action(label) }
            row.contentDescription = "$title 日程设置"
            label = row.getChildAt(2) as TextView
            return label
        }
        field("位置", R.drawable.ic_outline_location_on_24, d.location) { label -> editTextDialog("位置", d.location) { d.location = it.take(500); label.text = d.location.ifBlank { "选填" } } }
        form.section("")
        form.toggle("全天", d.allDay) { d.allDay = it; bind() }
        for (start in listOf(true, false)) {
            val title = if (start) "开始" else "结束"
            val row = form.setting(title)
            val date = LocalDate.parse(if (start) d.startDate else d.endDate)
            val pill = datePill(date, "$title 日期选择") { chosen ->
                if (start) {
                    val daySpan = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(d.startDate), LocalDate.parse(d.endDate))
                    d.startDate = chosen.toString(); d.endDate = chosen.plusDays(daySpan.coerceAtLeast(0)).toString()
                } else d.endDate = chosen.toString()
                bind()
            }
            if (resources.configuration.screenWidthDp < 400) { pill.text = date.format(DateTimeFormatter.ofPattern("yyyy/M/d")); pill.textSize = 13f }
            val controls = row()
            controls.addView(pill)
            if (!d.allDay) controls.addView(text(if (start) d.startTime else d.endTime, 14f, IOS_ACCENT).apply {
                gravity = Gravity.CENTER; setPadding(dp(11), dp(9), dp(11), dp(9))
                background = rounded(if (darkTheme()) 0xff3d3e47.toInt() else 0xfff0f0f4.toInt(), dp(18).toFloat())
                contentDescription = "$title 时间选择"
                setOnClickListener { pickTime(if (start) d.startTime else d.endTime) { value ->
                    if (start) {
                        d.startTime = value
                        if (d.startDate == d.endDate && !LocalTime.parse(d.endTime).isAfter(LocalTime.parse(value))) {
                            val end = LocalDate.parse(d.startDate).atTime(LocalTime.parse(value)).plusHours(1)
                            d.endDate = end.toLocalDate().toString(); d.endTime = end.toLocalTime().toString()
                        }
                    } else d.endTime = value
                    bind()
                } }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(7) })
            if (resources.configuration.fontScale > 1.35f) {
                row.orientation = LinearLayout.VERTICAL
                row.getChildAt(0).layoutParams = LinearLayout.LayoutParams(-1, -2)
                row.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            } else row.addView(controls)
        }
        form.section("")
        field("重复", R.drawable.ic_agenda_repeat, AgendaRules.repeats[d.repeat].orEmpty()) { label ->
            select("重复", AgendaRules.repeats.values.toList()) { d.repeat = AgendaRules.repeats.keys.elementAt(it); label.text = AgendaRules.repeats[d.repeat] }
        }
        form.section("")
        form.toggle("震动闹钟 / 强提醒", d.alarmEnabled) { enabled ->
            d.alarmEnabled = enabled; bind()
            if (enabled && Build.VERSION.SDK_INT >= 33 && !AgendaNotifications.allowed(this)) agendaNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (d.alarmEnabled) {
            field("提前多久提醒", R.drawable.ic_agenda_alarm, "${d.alarmAdvanceMinutes} 分钟") { label -> pickAgendaMinutes("提前多久提醒", d.alarmAdvanceMinutes) { d.alarmAdvanceMinutes = it; label.text = "$it 分钟" } }
            field("提醒模式", R.drawable.ic_agenda_alarm, AgendaRules.modes[d.alarmMode].orEmpty()) { label ->
                select("提醒模式", AgendaRules.modes.values.toList()) { d.alarmMode = AgendaRules.modes.keys.elementAt(it); label.text = AgendaRules.modes[d.alarmMode] }
            }
            form.addView(text("震动或响铃可从通知中停止，最长持续 2 分钟；系统勿扰和闹钟音量仍会影响提醒。", 12f, 0xff858992.toInt()).apply { setPadding(dp(14), dp(9), dp(14), 0) })
        }
        form.section("")
        form.toggle("倒计时常驻提醒", d.countdownEnabled, "仅显示倒计时；响铃或震动需另开强提醒") { enabled ->
            d.countdownEnabled = enabled; bind()
            if (enabled && Build.VERSION.SDK_INT >= 33 && !AgendaNotifications.allowed(this)) agendaNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (d.countdownEnabled) {
            field("提前几分钟显示", R.drawable.ic_twotone_access_time_24, "${d.countdownBeforeMinutes} 分钟") { label -> pickAgendaMinutes("提前几分钟显示", d.countdownBeforeMinutes) { d.countdownBeforeMinutes = it; label.text = "$it 分钟" } }
            field("开始后几分钟消失", R.drawable.ic_twotone_access_time_24, "${d.countdownAfterMinutes} 分钟") { label -> pickAgendaMinutes("开始后几分钟消失", d.countdownAfterMinutes) { d.countdownAfterMinutes = it; label.text = "$it 分钟" } }
        }
        if (d.alarmEnabled || d.countdownEnabled) {
            form.section("")
            val permission = form.setting("提醒权限", action = { showAgendaPermissions() })
            val status = text("", 12f, 0xff858992.toInt())
            permission.addView(status, 1)
            agendaPermissionRefresh = { status.text = if (!AgendaNotifications.allowed(this)) "通知未允许" else if (!AgendaNotifications.exact(this)) "可能延迟" else "已就绪" }
            agendaPermissionRefresh?.invoke()
        } else agendaPermissionRefresh = null
        form.section("")
        val tagLabel = field("标签", R.drawable.ic_agenda_tag, pickedTag?.name ?: "其他") { label -> chooseAgendaTag(d.tagId) { tag -> d.tagId = tag.id; pickedTag = tag; label.text = tagText(tag) } }
        tagLabel.text = tagText(pickedTag)
        form.section("备注")
        val notes = form.setting("").apply { removeAllViews() }
        notes.addView(EditText(this).apply {
            hint = tr("记录取件码、会议链接等补充信息"); contentDescription = "日程备注"; textSize = 15f
            setTextColor(ink(0xff202128.toInt())); background = null; minLines = 3; maxLines = 6; gravity = Gravity.TOP
            filters = arrayOf(android.text.InputFilter.LengthFilter(20000)); setText(d.note); doAfterTextChanged { d.note = it.toString() }
        }, LinearLayout.LayoutParams(-1, -2))
        if (agendaEditingId != 0L) {
            form.section("")
            form.setting("删除日程") {
                LabDialogBuilder(this).setTitle("删除这个日程？").setMessage("重复日程将一并删除，相关提醒也会取消。")
                    .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
                        lifecycleScope.launch {
                            vm.repository.dao.deleteAgendaEvent(agendaEditingId)
                            sheet.dismiss(); vm.reload(); SystemRefresh.update(this@showAgendaEditor)
                        }
                    }.show()
            }
        }
        localizeTree(form); saveState()
        scroll.post { scroll.scrollTo(0, oldY) }
    }
    bind()
    save.setOnClickListener {
        runCatching { AgendaRules.validate(d) }.onFailure { error(it) }.onSuccess {
            saving = true; saveState()
            val copy = d.copy(); val id = agendaEditingId
            lifecycleScope.launch {
                runCatching { vm.repository.saveAgenda(copy, id) }.onSuccess {
                    sheet.dismiss(); vm.reload(); SystemRefresh.update(this@showAgendaEditor)
                }.onFailure { saving = false; saveState(); error(it) }
            }
        }
    }
    sheet.setOnDismissListener {
        agendaSheet = null; agendaPermissionRefresh = null
        if (screen == "agendaEditor" && !isFinishing && !isChangingConfigurations) {
            screen = "agenda"; history.clear(); agendaEditingId = 0; agendaDraft = AgendaDraft(); render()
        }
    }
    sheet.show()
    sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    val available = (resources.displayMetrics.heightPixels - systemBarInsets.top - systemBarInsets.bottom - dp(24)).coerceAtLeast(dp(260))
    body.layoutParams = body.layoutParams.apply { height = available }
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(body) { view, insets ->
        val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
        val height = (resources.displayMetrics.heightPixels - bars.top - maxOf(bars.bottom, ime.bottom) - dp(16)).coerceAtLeast(dp(160))
        if (view.layoutParams.height != height) view.layoutParams = view.layoutParams.apply { this.height = height }
        insets
    }
    androidx.core.view.ViewCompat.requestApplyInsets(body)
    sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    localizeTree(body)
}
