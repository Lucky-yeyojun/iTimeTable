package com.itimetable.lab.ui

import android.content.Context
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import androidx.appcompat.widget.AppCompatTextView
import com.itimetable.lab.domain.*
import kotlin.math.abs

private class WeekChip(context: Context, val week: Int) : AppCompatTextView(context), Checkable {
    private var checked = false

    override fun isChecked() = checked

    override fun toggle() = setChecked(!checked)

    override fun setChecked(value: Boolean) {
        checked = value
        isSelected = value
        setTextColor(if (value) IOS_ACCENT else context.ink(0xff202128.toInt()))
        typeface =
            android.graphics.Typeface.create(
                "sans-serif",
                if (value) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL,
            )
        background =
            rounded(
                if (value) {
                    if (context.darkTheme()) 0xff653044.toInt() else 0xffffe1ea.toInt()
                } else if (context.darkTheme()) 0xff30323c.toInt() else 0xfff1f2f5.toInt(),
                context.dp(10).toFloat(),
            )
    }

    init {
        text = week.toString()
        textSize = 16f
        gravity = Gravity.CENTER
        contentDescription = "第${week}周"
        isFocusable = true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.CheckBox"
        info.isCheckable = true
        info.isChecked = checked
    }
}

private class WeekGrid(
    context: Context,
    val weeks: Int,
    val selected: MutableSet<Int>,
    val changed: () -> Unit,
) : GridLayout(context) {
    private val chips = mutableListOf<WeekChip>()
    private var anchor = 0
    private var downX = 0f
    private var downY = 0f
    private var baseline = emptySet<Int>()
    private var painting = false

    init {
        columnCount = 5
        for (week in 1..weeks) {
            val chip = WeekChip(context, week)
            chip.setOnClickListener {
                if (!selected.add(week)) selected.remove(week)
                chip.selectionTick()
                refresh()
                changed()
            }
            chips.add(chip)
            addView(
                chip,
                LayoutParams(spec((week - 1) / 5), spec((week - 1) % 5, 1f)).apply {
                    width = 0
                    height = context.dp(38)
                    setMargins(context.dp(4), context.dp(5), context.dp(4), context.dp(5))
                },
            )
        }
        refresh()
    }

    fun refresh() {
        chips.forEach { it.setChecked(it.week in selected) }
    }

    private fun hit(x: Float, y: Float) =
        chips.firstOrNull { x >= it.left && x < it.right && y >= it.top && y < it.bottom }?.week

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                anchor = hit(event.x, event.y) ?: 0
                downX = event.x
                downY = event.y
                baseline = selected.toSet()
                painting = false
                if (weeks <= 20 && anchor > 0) parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE ->
                if (anchor > 0) {
                    if (
                        !painting &&
                            maxOf(
                                abs(event.x - downX),
                                if (weeks <= 20) abs(event.y - downY) else 0f,
                            ) > ViewConfiguration.get(context).scaledTouchSlop
                    ) {
                        painting = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        val cancel = MotionEvent.obtain(event)
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                    }
                    if (painting) {
                        val target = hit(event.x, event.y) ?: return true
                        val range = minOf(anchor, target)..maxOf(anchor, target)
                        val next =
                            baseline.toMutableSet().apply {
                                for (w in range) if (anchor in baseline) remove(w) else add(w)
                            }
                        if (next != selected) {
                            selected.clear()
                            selected.addAll(next)
                            selectionTick()
                            refresh()
                            changed()
                        }
                        return true
                    }
                }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (painting) {
                    painting = false
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }
}

internal fun MainActivity.chooseNodes(m: Meeting, onSave: () -> Unit) {
    val (sheet, body) = iosSheet("节数", wheelContent = true)
    val gate = WheelSheetTouchGate(sheet.behavior)
    val wheels = row()
    val day = IosWheel(this, "星期", 1, 7, m.day, gate) { "周${Rules.dayNames[it-1]}" }
    val start = IosWheel(this, "开始节次", 1, data.table.nodes, m.startNode, gate) { "第${it}节" }
    val end =
        IosWheel(this, "结束节次", m.startNode, data.table.nodes, m.startNode + m.step - 1, gate) {
            "第${it}节"
        }
    start.onValueChanged = { value ->
        end.minimum = value
    }
    for (wheel in listOf(day, start, end)) wheels.addView(
        wheel,
        LinearLayout.LayoutParams(0, dp(228), 1f),
    )
    body.addView(wheels, LinearLayout.LayoutParams(-1, dp(250)).apply { topMargin = dp(16) })
    body.sheetSave(this) {
        m.day = day.value
        m.startNode = start.value
        m.step = end.value - start.value + 1
        sheet.dismiss()
        onSave()
    }
    sheet.present()
}

internal fun MainActivity.chooseWeeks(m: Meeting, onSave: () -> Unit) {
    val (sheet, body) = iosSheet("周数")
    val selected = (1..data.table.maxWeek).filter { Rules.active(m, it) }.toMutableSet()
    val presets =
        listOf(
            (1..data.table.maxWeek).filter { it % 2 == 1 }.toSet(),
            (1..data.table.maxWeek).filter { it % 2 == 0 }.toSet(),
            (1..data.table.maxWeek).toSet(),
        )
    val quick = row()
    val labels = mutableListOf<TextView>()
    fun refreshQuick() {
        labels.forEachIndexed { i, v ->
            v.text = (if (selected == presets[i]) "◉ " else "○ ") + listOf("单周", "双周", "全选")[i]
            v.setTextColor(if (selected == presets[i]) IOS_ACCENT else 0xff8b8d96.toInt())
        }
    }
    val grid = WeekGrid(this, data.table.maxWeek, selected) { refreshQuick() }
    listOf("单周", "双周", "全选").forEachIndexed { index, label ->
        val view =
            text(label, 14f).apply {
                gravity = Gravity.CENTER
                contentDescription = "快捷$label"
                setOnClickListener {
                    if (selected == presets[index]) selected.clear()
                    else {
                        selected.clear()
                        selected.addAll(presets[index])
                    }
                    selectionTick()
                    grid.refresh()
                    refreshQuick()
                }
            }
        labels.add(view)
        quick.addView(view, LinearLayout.LayoutParams(0, dp(50), 1f))
    }
    refreshQuick()
    body.addView(quick)
    val scroll =
        InsetScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(grid)
        }
    body.addView(
        scroll,
        LinearLayout.LayoutParams(-1, minOf(dp(320), dp(48) * ((data.table.maxWeek + 4) / 5)))
            .apply { topMargin = dp(8) },
    )
    body.addView(
        text("按日期范围选择", 12f, IOS_ACCENT).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
            setOnClickListener {
                val (rangeSheet, rangeBody) = iosSheet("按日期选择")
                var from = Rules.courseDate(data.table.startDate, m.startWeek, m.day)
                var to = Rules.courseDate(data.table.startDate, m.endWeek, m.day)
                rangeBody.section("课程日期范围")
                rangeBody.dateSetting("开始日期", from) { from = it }
                rangeBody.dateSetting("结束日期", to) { to = it }
                rangeBody.sheetSave(this@chooseWeeks) {
                    val a = Rules.week(data.table.startDate, from)
                    val b = Rules.week(data.table.startDate, to)
                    if (a !in 1..data.table.maxWeek || b !in a..data.table.maxWeek) {
                        toast("日期范围超出学期或结束日期早于开始日期")
                        return@sheetSave
                    }
                    selected.clear()
                    selected.addAll(a..b)
                    grid.refresh()
                    refreshQuick()
                    rangeSheet.dismiss()
                }
                rangeSheet.present()
            }
        }
    )
    body.sheetSave(this) {
        if (selected.isEmpty()) {
            toast("至少选择一周")
            return@sheetSave
        }
        val values = selected.sorted()
        m.startWeek = values.first()
        m.endWeek = values.last()
        m.type = 0
        m.weeks = if (values.size == m.endWeek - m.startWeek + 1) "" else values.joinToString(",")
        sheet.dismiss()
        onSave()
    }
    sheet.present()
}
