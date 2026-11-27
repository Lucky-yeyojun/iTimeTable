package com.wakeup.lab.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal fun LinearLayout.dateSetting(
    title: String,
    selected: LocalDate,
    action: (LocalDate) -> Unit,
) {
    val owner = context as MainActivity
    val row = setting(title)
    val pill =
        context
            .text(selected.format(DateTimeFormatter.ofPattern("yyyy年M月d日")), 14f, IOS_ACCENT)
            .apply {
                gravity = Gravity.CENTER
                setPadding(context.dp(11), context.dp(7), context.dp(11), context.dp(7))
                background =
                    rounded(
                        if (context.darkTheme()) 0xff3d3e47.toInt() else 0xfff0f0f4.toInt(),
                        context.dp(18).toFloat(),
                    )
                contentDescription = "$title 日期选择"
                setOnClickListener { owner.showDatePopover(this, selected, action) }
            }
    row.addView(pill)
    row.setOnClickListener { pill.performClick() }
}

internal fun MainActivity.showDatePopover(
    anchor: View,
    selected: LocalDate,
    action: (LocalDate) -> Unit,
) {
    val width = minOf(dp(320), resources.displayMetrics.widthPixels - dp(32))
    var month = YearMonth.from(selected)
    val panel = GlassPanel(this, glassScene, 27).apply { adaptsToBackdrop = false }
    val body =
        column().apply {
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background =
                rounded(
                    if (darkTheme()) 0xf5252630.toInt() else 0xf5f7f7fa.toInt(),
                    dp(27).toFloat(),
                )
        }
    panel.addView(body, FrameLayout.LayoutParams(-1, -2))
    val popup =
        PopupWindow(panel, width, -2, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dp(16).toFloat()
        }
    fun renderCalendar() {
        body.removeAllViews()
        val header = row()
        header.addView(
            text("${month.year}年${month.monthValue}月", 18f, 0xff202128.toInt(), true),
            LinearLayout.LayoutParams(0, dp(44), 1f),
        )
        fun arrow(label: String, delta: Long) =
            text(label, 28f, 0xff202128.toInt()).apply {
                gravity = Gravity.CENTER
                contentDescription = if (delta < 0) "上个月" else "下个月"
                setOnClickListener {
                    month = month.plusMonths(delta)
                    renderCalendar()
                }
            }
        header.addView(arrow("‹", -1), LinearLayout.LayoutParams(dp(38), dp(44)))
        header.addView(arrow("›", 1), LinearLayout.LayoutParams(dp(38), dp(44)))
        body.addView(header)
        val weekdays = row()
        listOf("一", "二", "三", "四", "五", "六", "日").forEach { day ->
            weekdays.addView(
                text(day, 11f, 0xff9699a2.toInt()).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, dp(28), 1f),
            )
        }
        body.addView(weekdays)
        val offset = month.atDay(1).dayOfWeek.value - 1
        val rows = (offset + month.lengthOfMonth() + 6) / 7
        for (r in 0 until rows) {
            val row = row()
            for (c in 0..6) {
                val day = r * 7 + c - offset + 1
                val cell = FrameLayout(this)
                if (day in 1..month.lengthOfMonth()) {
                    val date = month.atDay(day)
                    cell.addView(
                        text(
                                day.toString(),
                                16f,
                                if (date == selected) IOS_ACCENT else ink(0xff202128.toInt()),
                                date == selected,
                            )
                            .apply {
                                gravity = Gravity.CENTER
                                includeFontPadding = false
                                if (date == selected)
                                    background =
                                        rounded(
                                            if (darkTheme()) 0xff653044.toInt()
                                            else 0xffffe0e9.toInt(),
                                            dp(19).toFloat(),
                                        )
                                contentDescription = "选择日期 $date"
                                setOnClickListener {
                                    popup.dismiss()
                                    action(date)
                                }
                            },
                        FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER),
                    )
                }
                row.addView(cell, LinearLayout.LayoutParams(0, dp(40), 1f))
            }
            body.addView(row)
        }
    }
    renderCalendar()
    // Move the trigger up inside its scroll view when needed, so the card can open below it.
    val position = IntArray(2)
    anchor.getLocationOnScreen(position)
    body.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
    )
    val needed = body.measuredHeight + dp(10)
    val available =
        resources.displayMetrics.heightPixels - systemBarInsets.bottom - position[1] - anchor.height
    var parent = anchor.parent
    while (parent != null && parent !is ScrollView) parent = parent.parent
    if (needed > available && parent is ScrollView)
        parent.scrollBy(
            0,
            minOf(needed - available, (position[1] - systemBarInsets.top - dp(76)).coerceAtLeast(0)),
        )
    val offsetX = -(width - anchor.width).coerceAtLeast(0)
    popup.showAsDropDown(anchor, offsetX, dp(8), Gravity.START)
}
