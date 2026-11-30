package com.itimetable.lab.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.ui.LabDialogBuilder as MaterialAlertDialogBuilder
import java.time.LocalTime

internal fun MainActivity.newCourse(day: Int = 1, node: Int = 1, span: Int? = null) {
    editingId = 0
    draft =
        CourseDraft(
            color = Transfer.palette[data.courses.size % Transfer.palette.size],
            meetings =
                mutableListOf(
                    Meeting(
                        day,
                        node,
                        span ?: if (node < data.table.nodes) 2 else 1,
                        endWeek = data.table.maxWeek,
                    )
                ),
        )
    navigate("editor")
}

internal fun MainActivity.pickTime(value: String, onTime: (String) -> Unit) {
    val t = runCatching { LocalTime.parse(value) }.getOrDefault(LocalTime.of(8, 0))
    val (sheet, body) = iosSheet("选择时间", wheelContent = true)
    val gate = WheelSheetTouchGate(sheet.behavior)
    val hour = IosWheel(this, "小时", 0, 23, t.hour, gate) { "%02d".format(it) }
    val minute = IosWheel(this, "分钟", 0, 59, t.minute, gate) { "%02d".format(it) }
    val wheels = row().apply { gravity = Gravity.CENTER_VERTICAL }
    wheels.addView(hour, LinearLayout.LayoutParams(0, dp(228), 1f))
    wheels.addView(
        text(":", 24f).apply { gravity = Gravity.CENTER },
        LinearLayout.LayoutParams(dp(24), -1),
    )
    wheels.addView(minute, LinearLayout.LayoutParams(0, dp(228), 1f))
    body.addView(wheels, LinearLayout.LayoutParams(-1, dp(250)).apply { topMargin = dp(16) })
    body.sheetSave(this) {
        val selected =
            LocalTime.of(hour.value, minute.value)
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        runCatching { onTime(selected) }.onSuccess { sheet.dismiss() }.onFailure { error(it) }
    }
    sheet.present()
}

internal fun MainActivity.showColors(onColor: (String) -> Unit) {
    val colors =
        (Transfer.palette +
            listOf(
                "#F06292",
                "#4DB6AC",
                "#7986CB",
                "#FFB74D",
                "#A1887F",
                "#90A4AE",
                "#81C784",
                "#BA68C8",
            ))
    val grid =
        GridLayout(this).apply {
            columnCount = 4
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
    val dialog =
        MaterialAlertDialogBuilder(this)
            .setTitle("选取颜色")
            .setView(grid)
            .setNeutralButton("自定义") { _, _ ->
                editTextDialog("颜色（#RRGGBB）", "#") { s ->
                    Color.parseColor(s)
                    onColor(s)
                }
            }
            .setNegativeButton("取消", null)
            .create()
    colors.forEach { c ->
        grid.addView(
            View(this).apply {
                background = rounded(Color.parseColor(c), dp(12).toFloat())
                contentDescription = c
                setOnClickListener {
                    dialog.dismiss()
                    onColor(c)
                }
            },
            GridLayout.LayoutParams().apply {
                width = dp(52)
                height = dp(52)
                setMargins(dp(6), dp(6), dp(6), dp(6))
            },
        )
    }
    dialog.show()
}

internal fun MainActivity.showCourse(full: FullCourse) {
    showCourseSheet(full)
}

internal fun MainActivity.showCourses() {
    val body = page("已添课程", "添加") { newCourse() }
    if (data.importBatches.isNotEmpty()) body.setting("完善导入信息", "首周日期、上课时间与待排课程") { navigate("smartStatus") }
    body.section("${data.table.name} · ${data.courses.size} 门课程")
    if (data.courses.isEmpty()) body.setting("还没有添加课程", "点击右上角添加课程")
    data.courses.forEach { c ->
        body.setting(
            c.course.name,
            c.sessions.joinToString("\n") {
                val m = it.meeting
                "周${Rules.dayNames[m.day-1]}  第${m.startNode}-${m.startNode+m.step-1}节  ${Rules.weekText(m)}"
            }.ifBlank { "已保存 · 排课信息待完善" },
            action = { showCourse(c) },
        )
    }
    body.section("课程工具")
    body.setting("调课工具", action = { navigate("shift") })
}

internal fun MainActivity.showTables() {
    val body = page("课表管理", "新建") { newTable() }
    data.tables.forEach { table ->
        if (body.childCount > 0)
            body.addView(android.view.View(this), LinearLayout.LayoutParams(-1, dp(12)))
        val group = compactGroup(body).apply { tag = "table_management:${table.id}" }
        fun open(destination: String) {
            selectedWeek = 0
            if (destination == "schedule") history.clear() else history.add("tables")
            screen = destination
            if (table.id == data.table.id) {
                selectedWeek = Rules.week(table.startDate).coerceIn(1, table.maxWeek)
                render()
            } else vm.change { setting("currentTable", table.id.toString()) }
        }
        compactOption(
            group,
            table.name,
            if (table.id == data.table.id) "当前课表" else "${table.maxWeek} 周",
        ) { anchor ->
            choiceMenu(anchor, listOf("切换到此课表", "课表设置")) { index ->
                open(if (index == 0) "schedule" else "tableSettings")
            }
        }
        compactOption(group, "课表操作", "重命名、复制、删除") { anchor ->
            choiceMenu(anchor, listOf("重命名", "复制课表", "删除课表")) { index ->
                when (index) {
                    0 ->
                        editTextDialog("课表名称", table.name) { name ->
                            require(name.isNotBlank()) { "名称不能为空" }
                            vm.change { dao.update(table.copy(name = name)) }
                        }
                    1 -> vm.change { copyTable(table) }
                    2 ->
                        if (data.tables.size == 1) toast("至少保留一张课表")
                        else
                            MaterialAlertDialogBuilder(this)
                                .setTitle("删除课表？")
                                .setMessage("「${table.name}」及其中的课程将被删除。")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("删除") { _, _ ->
                                    vm.change { dao.deleteTable(table.id) }
                                    selectedWeek = 0
                                }
                                .show()
                }
            }
        }
    }
}
