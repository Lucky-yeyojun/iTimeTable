package com.itimetable.lab.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.data.FullCourse
import com.itimetable.lab.domain.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun MainActivity.selectedScheduleDate() =
    selectedDate?.takeIf { Rules.week(data.table.startDate, it) == selectedWeek }

internal fun MainActivity.scheduleDate() = selectedScheduleDate() ?: LocalDate.now()

internal fun MainActivity.scheduleDateStatus(): String {
    selectedScheduleDate()?.let {
        return "周${Rules.dayNames[it.dayOfWeek.value - 1]}" +
            if (it != LocalDate.now()) " · 非今日" else ""
    }
    val actual = Rules.week(data.table.startDate)
    return when {
        actual < 1 -> "学期未开始"
        actual > data.table.maxWeek -> "学期已结束"
        selectedWeek == actual -> "周${Rules.dayNames[LocalDate.now().dayOfWeek.value - 1]}"
        else -> "非本周"
    }
}

internal fun MainActivity.showDateCourses(date: LocalDate) {
    val week = Rules.week(data.table.startDate, date)
    val day = date.dayOfWeek.value
    val entries =
        data.courses
            .flatMap { course -> course.sessions.map { course to it.meeting } }
            .filter { it.second.day == day && ScheduleDisplay.visible(it.second, week, data.style) }
            .sortedWith(
                compareBy<Pair<FullCourse, Meeting>> { !Rules.active(it.second, week) }
                    .thenBy { it.second.startNode }
                    .thenBy { it.first.course.name }
            )
    val sheet = GuardedBottomSheetDialog(this)
    val body = column().apply { setPadding(dp(18), dp(12), dp(18), dp(20)) }
    body.addView(
        View(this).apply { background = rounded(0xffbfc2ca.toInt(), dp(2).toFloat()) },
        LinearLayout.LayoutParams(dp(32), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(14)
        },
    )
    val heading = row()
    heading.addView(
        text(
                "${date.format(DateTimeFormatter.ofPattern("M月d日"))} 周${Rules.dayNames[day - 1]}",
                19f,
                0xff202128.toInt(),
                true,
            )
            .apply { contentDescription = "当天课程 $date" },
        LinearLayout.LayoutParams(0, dp(40), 1f),
    )
    heading.addView(
        text("完成", 14f, IOS_ACCENT).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, 0, 0)
            setOnClickListener { sheet.dismiss() }
        },
        LinearLayout.LayoutParams(dp(48), dp(44)),
    )
    body.addView(heading)
    body.addView(
        text(
            "${date.year}年 · 第 $week 周 · ${entries.map { it.first.course.id }.distinct().size} 门课程",
            12f,
            0xff77767f.toInt(),
        ),
        LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) },
    )
    val maxHeight =
        (resources.displayMetrics.heightPixels -
                systemBarInsets.top -
                systemBarInsets.bottom -
                dp(220))
            .coerceAtLeast(dp(140))
    val scroll =
        object : InsetScrollView(this) {
                override fun onMeasure(w: Int, h: Int) {
                    super.onMeasure(
                        w,
                        View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST),
                    )
                }
            }
            .apply { isVerticalScrollBarEnabled = false }
    val list = column()
    if (entries.isEmpty())
        list.addView(
            text("当天没有课程", 15f, 0xff77767f.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(28), 0, dp(28))
            },
            LinearLayout.LayoutParams(-1, -2),
        )
    entries.forEachIndexed { index, (course, meeting) ->
        val active = Rules.active(meeting, week)
        val item =
            row().apply {
                minimumHeight = dp(88)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = insetRowBackground(index == 0, index == entries.lastIndex)
                contentDescription =
                    "$date ${course.course.name} 第${meeting.startNode}至${meeting.startNode + meeting.step - 1}节" +
                        if (active) "" else " 非本周"
                isFocusable = true
                setOnClickListener {
                    sheet.dismiss()
                    showCourseSheet(course, meeting)
                }
            }
        item.addView(
            View(this).apply {
                background =
                    rounded(
                        runCatching { Color.parseColor(course.course.color) }
                            .getOrDefault(IOS_ACCENT),
                        dp(2).toFloat(),
                    )
            },
            LinearLayout.LayoutParams(dp(4), dp(36)).apply { rightMargin = dp(13) },
        )
        val labels = column()
        labels.addView(text(course.course.name, 16f, 0xff202128.toInt(), true))
        val start =
            if (meeting.ownTime) meeting.startTime
            else data.times.getOrNull(meeting.startNode - 1)?.first.orEmpty()
        val end =
            if (meeting.ownTime) meeting.endTime
            else data.times.getOrNull(meeting.startNode + meeting.step - 2)?.second.orEmpty()
        val clock = if (start.isBlank() || end.isBlank()) "未设置时间" else "$start–$end"
        labels.addView(
            text(
                    "第${meeting.startNode}–${meeting.startNode + meeting.step - 1}节 · $clock",
                    12f,
                    0xff646778.toInt(),
                )
                .apply { setPadding(0, dp(5), 0, 0) }
        )
        val place =
            listOf(meeting.room, meeting.teacher).filter { it.isNotBlank() }.joinToString(" · ")
        if (place.isNotBlank())
            labels.addView(
                text(place, 12f, 0xff646778.toInt()).apply { setPadding(0, dp(4), 0, 0) }
            )
        if (!active)
            labels.addView(
                text("非本周 · ${Rules.weekText(meeting)}", 11f, IOS_ACCENT).apply {
                    setPadding(0, dp(4), 0, 0)
                }
            )
        item.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        item.addView(text("›", 24f, 0xffa4a7af.toInt()), LinearLayout.LayoutParams(dp(18), -2))
        list.addView(item, LinearLayout.LayoutParams(-1, -2))
    }
    scroll.addView(list)
    body.addView(scroll, LinearLayout.LayoutParams(-1, -2))
    body.addView(
        text("添加当天课程", 15f, IOS_ACCENT, true).apply {
            gravity = Gravity.CENTER
            background =
                rounded(
                    if (darkTheme()) 0xff3b2934.toInt() else 0xffffe5ed.toInt(),
                    dp(16).toFloat(),
                )
            setOnClickListener {
                sheet.dismiss()
                newCourse(day, 1)
            }
        },
        LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(14) },
    )
    applyGlassSheet(sheet, body)
    sheet.show()
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
}
