package com.itimetable.lab.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.*
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

private data class AgendaEntry(
    val title: String,
    val start: LocalTime,
    val end: String,
    val allDay: Boolean,
    val location: String,
    val color: Int,
    val label: String,
    val event: AgendaEvent? = null,
    val course: FullCourse? = null,
    val occurrence: AgendaOccurrence? = null,
    val completed: Boolean = false,
) {
    val key
        get() =
            if (event != null) "agenda_card:${event.id}:${occurrence!!.start.toLocalDate()}"
            else "agenda_card:course:${course?.course?.id}:$start"
}

internal fun MainActivity.showAgenda() {
    val zone = ZoneId.systemDefault()
    val entries = mutableListOf<AgendaEntry>()
    data.agendaEvents.forEach { event ->
        AgendaRules.onDate(event.details, agendaDate, zone).forEach { occurrence ->
            val state = data.completion(event.id, occurrence.start.toLocalDate())
            if (state?.hidden == true) return@forEach
            val tag = data.agendaTags.firstOrNull { it.id == event.details.tagId }
            entries +=
                AgendaEntry(
                    event.details.title,
                    occurrence.start.toLocalTime(),
                    occurrence.end.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm")),
                    event.details.allDay,
                    event.details.location,
                    runCatching { Color.parseColor(tag?.color ?: "#3760E8") }
                        .getOrDefault(IOS_ACCENT),
                    tag?.name ?: "其他",
                    event = event,
                    occurrence = occurrence,
                    completed = state != null,
                )
        }
    }
    val todo = entries.count { !it.completed }
    val done = entries.count { it.completed }
    val body =
        insetPage(
            "日程",
            "今天",
            {
                agendaDate = LocalDate.now()
                render()
            },
            if (done == 0) "待办 $todo 项" else "待办 $todo 项 · 已完成 $done 项",
        )
    val dateRow = row().apply { setPadding(dp(4), dp(3), dp(4), dp(12)) }
    dateRow.addView(
        datePill(agendaDate, "日程日期选择") {
            agendaDate = it
            render()
        },
        LinearLayout.LayoutParams(0, dp(40), 1f),
    )
    listOf(-1L, 1L).forEach { delta ->
        dateRow.addView(
            text(if (delta < 0) "‹" else "›", 28f, IOS_ACCENT).apply {
                gravity = Gravity.CENTER
                contentDescription = if (delta < 0) "前一天" else "后一天"
                setOnClickListener {
                    agendaDate = agendaDate.plusDays(delta)
                    render()
                }
            },
            LinearLayout.LayoutParams(dp(40), dp(40)),
        )
    }
    body.addView(dateRow)
    if (AgendaAlarmService.state.value.count > 0)
        body.addView(
            button("停止当前日程提醒") {
                startService(Intent(this, AgendaAlarmService::class.java).setAction("STOP"))
            },
            LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) },
        )
    addAgendaCountdown(body, zone)
    val week = Rules.week(data.table.startDate, agendaDate)
    data.courses.forEach { course ->
        course.sessions
            .filter {
                it.meeting.day == agendaDate.dayOfWeek.value && Rules.active(it.meeting, week)
            }
            .forEach { session ->
                val m = session.meeting
                entries +=
                    AgendaEntry(
                        course.course.name,
                        runCatching {
                                LocalTime.parse(
                                    if (m.ownTime) m.startTime
                                    else data.times.getOrNull(m.startNode - 1)?.first.orEmpty()
                                )
                            }
                            .getOrDefault(LocalTime.MAX),
                        (if (m.ownTime) m.endTime
                            else data.times.getOrNull(m.startNode + m.step - 2)?.second.orEmpty())
                            .ifBlank { "待定" },
                        false,
                        m.room,
                        runCatching { Color.parseColor(course.course.color) }
                            .getOrDefault(IOS_ACCENT),
                        "课程",
                        course = course,
                    )
            }
    }
    val ordered =
        entries.sortedWith(compareByDescending<AgendaEntry> { it.allDay }.thenBy { it.start })
    ordered.filter { !it.completed }.forEach { addAgendaCard(body, it, week) }
    if (entries.isEmpty()) {
        body.addView(
            text("这一天暂无日程或课程", 14f, 0xff92959e.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(45), 0, dp(16))
            }
        )
        body.addView(button("添加日程") { newAgenda() }, LinearLayout.LayoutParams(-1, dp(44)))
    }
    if (done > 0) {
        body.addView(
            View(this).apply {
                setBackgroundColor(if (darkTheme()) 0xff3a3d46.toInt() else 0xffdedfe5.toInt())
            },
            LinearLayout.LayoutParams(-1, 1).apply { setMargins(dp(3), dp(9), dp(3), dp(3)) },
        )
        val section = row()
        val label =
            text(
                    "已完成 ($done) ${if (agendaCompletedExpanded) "⌄" else "›"}",
                    13f,
                    0xff9397a0.toInt(),
                )
                .apply {
                    gravity = Gravity.CENTER_VERTICAL
                    contentDescription = "折叠或展开已完成日程"
                }
        section.addView(label, LinearLayout.LayoutParams(0, dp(40), 1f))
        section.addView(
            text("清空", 12f, 0xff9397a0.toInt()).apply {
                gravity = Gravity.CENTER
                contentDescription = "清空当天已完成日程"
                setOnClickListener {
                    val date = agendaDate
                    LabDialogBuilder(this@showAgenda)
                        .setTitle("清空这一天的已完成日程？")
                        .setMessage("仅清理已完成实例，未完成和未来重复日程不受影响。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空") { _, _ ->
                            agendaAnimateNext = true
                            vm.change { clearCompletedAgenda(date) }
                        }
                        .show()
                }
            },
            LinearLayout.LayoutParams(dp(48), dp(40)),
        )
        body.addView(section)
        val completed = column()
        ordered.filter { it.completed }.forEach { addAgendaCard(completed, it, week) }
        body.addView(completed)
        completed.visibility = if (agendaCompletedExpanded) View.VISIBLE else View.GONE
        label.setOnClickListener {
            agendaCompletedExpanded = !agendaCompletedExpanded
            label.text = "已完成 ($done) ${if (agendaCompletedExpanded) "⌄" else "›"}"
            if (glassScene.reducedMotion)
                completed.visibility = if (agendaCompletedExpanded) View.VISIBLE else View.GONE
            else {
                completed.measure(
                    View.MeasureSpec.makeMeasureSpec(body.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                val full = completed.measuredHeight
                val open = agendaCompletedExpanded
                completed.visibility = View.VISIBLE
                ValueAnimator.ofInt(if (open) 0 else completed.height, if (open) full else 0)
                    .apply {
                        duration = 230
                        addUpdateListener {
                            completed.layoutParams =
                                completed.layoutParams.apply { height = it.animatedValue as Int }
                        }
                        addListener(
                            object : android.animation.AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: android.animation.Animator) {
                                    completed.visibility = if (open) View.VISIBLE else View.GONE
                                    completed.layoutParams =
                                        completed.layoutParams.apply { height = -2 }
                                }
                            }
                        )
                        start()
                    }
            }
        }
    }
    applyAgendaMoveAnimation()
}

private fun MainActivity.addAgendaCard(parent: LinearLayout, entry: AgendaEntry, week: Int) {
    val grey = 0xff969ba5.toInt()
    val ink = if (entry.completed) grey else ink(0xff24262e.toInt())
    val color =
        if (entry.completed) (if (darkTheme()) 0xff626774.toInt() else 0xffc2c6cd.toInt())
        else entry.color
    val surface =
        row().apply {
            setPadding(dp(10), dp(4), dp(9), dp(4))
            background =
                rounded(
                    if (entry.completed)
                        (if (darkTheme()) 0xff2c2f36.toInt() else 0xffe8eaee.toInt())
                    else (if (darkTheme()) 0xff25262d.toInt() else Color.WHITE),
                    dp(16).toFloat(),
                )
            contentDescription = "${if (entry.completed) "已完成" else entry.label} ${entry.title}"
            setOnClickListener {
                entry.event?.let { showAgendaDetail(it, entry.occurrence) }
                    ?: entry.course?.let { course ->
                        showCourseSheet(
                            course,
                            course.sessions
                                .firstOrNull {
                                    it.meeting.day == agendaDate.dayOfWeek.value &&
                                        Rules.active(it.meeting, week)
                                }
                                ?.meeting,
                        )
                    }
            }
        }
    surface.addView(
        column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(
                text(
                    if (entry.allDay) "全天"
                    else if (entry.start == LocalTime.MAX) "待定"
                    else entry.start.format(DateTimeFormatter.ofPattern("HH:mm")),
                    11.5f,
                    ink,
                )
            )
            if (!entry.allDay)
                addView(
                    text(entry.end, 9.5f, if (entry.completed) grey else 0xff91959f.toInt()).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setPadding(0, dp(3), 0, 0)
                    }
                )
        },
        LinearLayout.LayoutParams(dp(46), -2),
    )
    surface.addView(
        View(this).apply { background = rounded(color, dp(2).toFloat()) },
        LinearLayout.LayoutParams(dp(3), dp(30)).apply { marginEnd = dp(9) },
    )
    surface.addView(
        column().apply {
            addView(
                text(entry.title, 14.5f, ink, true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            )
            if (entry.location.isNotBlank())
                addView(
                    text(entry.location, 10.5f, if (entry.completed) grey else 0xff91959f.toInt())
                        .apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setPadding(0, dp(2), 0, 0)
                        }
                )
        },
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    entry.event?.let { event ->
        val check =
            AgendaCheckView(this).apply {
                completed = entry.completed
                contentDescription = "${if (completed) "取消完成" else "完成日程"} ${entry.title}"
                setOnClickListener {
                    if (!isEnabled) return@setOnClickListener
                    isEnabled = false
                    feedback(!entry.completed, !glassScene.reducedMotion)
                    selectionTick()
                    agendaAnimateNext = true
                    deferUiRefresh(320)
                    lifecycleScope.launch {
                        runCatching {
                                val record =
                                    withContext(Dispatchers.IO) {
                                        AgendaCompletion.toggle(
                                            this@addAgendaCard,
                                            event.id,
                                            entry.occurrence!!.start.toLocalDate(),
                                        )
                                    }
                                vm.reload()
                                if (record?.mode == AgendaCompletionRules.AUTO && !record.hidden)
                                    notice("将在 10 秒后删除", "撤销", 10000) {
                                        agendaAnimateNext = true
                                        lifecycleScope.launch {
                                            AgendaCompletion.undo(
                                                this@addAgendaCard,
                                                event.id,
                                                entry.occurrence!!.start.toLocalDate(),
                                            )
                                            vm.reload()
                                            SystemRefresh.update(this@addAgendaCard)
                                        }
                                    }
                                SystemRefresh.update(this@addAgendaCard)
                            }
                            .onFailure {
                                isEnabled = true
                                vm.reload()
                                error(it)
                            }
                    }
                }
            }
        surface.addView(check, LinearLayout.LayoutParams(dp(38), dp(48)))
    }
    surface.addView(
        text(entry.label, 9.5f, if (entry.completed) grey else entry.color).apply {
            maxWidth = dp(52)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(6), dp(4), dp(6), dp(4))
            gravity = Gravity.CENTER
            background =
                rounded(
                    if (entry.completed)
                        (if (darkTheme()) 0xff363a43.toInt() else 0xffe0e3e8.toInt())
                    else (entry.color and 0xffffff) or 0x16000000,
                    dp(6).toFloat(),
                )
        },
        LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(3) },
    )
    val card =
        if (entry.completed && entry.event != null)
            SwipeAgendaCard(this, surface) {
                agendaAnimateNext = true
                vm.change {
                    removeAgendaOccurrence(entry.event.id, entry.occurrence!!.start.toLocalDate())
                }
            }
        else surface
    card.tag = entry.key
    parent.addView(card, LinearLayout.LayoutParams(-1, dp(60)).apply { bottomMargin = dp(8) })
}

internal fun MainActivity.captureAgendaPositions() {
    agendaMovePositions.clear()
    if (!agendaAnimateNext || glassScene.reducedMotion) return
    fun visit(view: View) {
        val tag = view.tag as? String
        if (tag?.startsWith("agenda_card:") == true) {
            val xy = IntArray(2)
            view.getLocationOnScreen(xy)
            agendaMovePositions[tag] = xy[1]
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
    }
    visit(root)
}

private fun MainActivity.applyAgendaMoveAnimation() {
    if (!agendaAnimateNext) return
    agendaAnimateNext = false
    val before = agendaMovePositions.toMap()
    root.doOnPreDraw {
        fun visit(view: View) {
            before[view.tag as? String]?.let { old ->
                val xy = IntArray(2)
                view.getLocationOnScreen(xy)
                val delta = old - xy[1]
                if (delta != 0 && !glassScene.reducedMotion) {
                    view.translationY = delta.toFloat()
                    view
                        .animate()
                        .translationY(0f)
                        .setDuration(390)
                        .setInterpolator(OvershootInterpolator(.45f))
                        .start()
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(root)
    }
}

private fun MainActivity.addAgendaCountdown(body: LinearLayout, zone: ZoneId) {
    val now = Instant.now()
    val countdown =
        data.agendaEvents
            .mapNotNull { event ->
                if (!event.details.countdownEnabled) null
                else
                    AgendaRules.countdown(event.details, now, zone)
                        ?.takeIf {
                            data.completion(event.id, it.start.toLocalDate()) == null &&
                                AgendaRules.countdownVisible(event.details, it, now)
                        }
                        ?.let { event to it }
            }
            .minByOrNull { it.second.start } ?: return
    val (event, occurrence) = countdown
    val banner =
        row().apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background =
                rounded(
                    if (darkTheme()) 0xff30394f.toInt() else 0xffedf0f8.toInt(),
                    dp(14).toFloat(),
                )
        }
    banner.addView(
        text(event.details.title, 13f, ink(0xff25334c.toInt()), true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    banner.addView(
        Chronometer(this).apply {
            textSize = 12f
            setTextColor(IOS_ACCENT)
            base =
                SystemClock.elapsedRealtime() + occurrence.start.toInstant().toEpochMilli() -
                    System.currentTimeMillis()
            var countingDown = now < occurrence.start.toInstant()
            if (android.os.Build.VERSION.SDK_INT >= 24) isCountDown = countingDown
            format = if (countingDown) "%s 后开始" else "已开始 %s"
            setOnChronometerTickListener {
                if (
                    Instant.now() >=
                        occurrence.start
                            .toInstant()
                            .plusSeconds(event.details.countdownAfterMinutes * 60L)
                ) {
                    stop()
                    if (screen == "agenda") render()
                } else if (countingDown && Instant.now() >= occurrence.start.toInstant()) {
                    countingDown = false
                    if (android.os.Build.VERSION.SDK_INT >= 24) isCountDown = false
                    format = "已开始 %s"
                }
            }
            addOnAttachStateChangeListener(
                object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        start()
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        stop()
                    }
                }
            )
        }
    )
    banner.setOnClickListener {
        agendaDate = occurrence.start.toLocalDate()
        render()
    }
    body.addView(banner, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
}
