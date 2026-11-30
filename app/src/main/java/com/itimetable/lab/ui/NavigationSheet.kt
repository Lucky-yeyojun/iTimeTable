package com.itimetable.lab.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import com.itimetable.lab.R

internal fun MainActivity.showReferenceMore() {
    val sheet = GuardedBottomSheetDialog(this)
    val body =
        column().apply {
            setPadding(dp(16), dp(16), dp(16), dp(16))
            clipChildren = false
            clipToPadding = false
        }
    fun textAction(label: String, action: () -> Unit) =
        text(tr(label), 12f, ink(0xff4c609b.toInt())).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { action() }
        }
    val weekHeader =
        FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
    val weekTitle = text("${tr("周数")} · ${weekLabel(selectedWeek)}", 12f, ink(0xff4c609b.toInt()))
    weekHeader.addView(weekTitle, FrameLayout.LayoutParams(-2, -1).apply { leftMargin = dp(16) })
    weekHeader.addView(
        textAction("修改当前周") {
            sheet.dismiss()
            showWeekPicker()
        },
        FrameLayout.LayoutParams(-2, dp(48), Gravity.END).apply { topMargin = -dp(16) },
    )
    body.addView(weekHeader, LinearLayout.LayoutParams(-1, dp(18)))
    val slider =
        WeekSlider(this, data.table.maxWeek, selectedWeek).apply {
            onWeekChanged = { week ->
                selectedWeek = week
                weekTitle.text = "${tr("周数")} · ${weekLabel(week)}"
            }
        }
    body.addView(slider, LinearLayout.LayoutParams(-1, dp(48)))
    val tableHeader = FrameLayout(this).apply { clipChildren = false }
    tableHeader.addView(
        text(tr("课表"), 12f, ink(0xff4c609b.toInt())),
        FrameLayout.LayoutParams(-2, dp(18)).apply { leftMargin = dp(16) },
    )
    tableHeader.addView(
        textAction("管理") {
            sheet.dismiss()
            navigate("tables")
        },
        FrameLayout.LayoutParams(dp(40), dp(48), Gravity.END).apply { topMargin = -dp(16) },
    )
    tableHeader.addView(
        textAction("新建课表") {
            sheet.dismiss()
            newTable()
        },
        FrameLayout.LayoutParams(dp(64), dp(48), Gravity.END).apply {
            rightMargin = dp(40)
            topMargin = -dp(16)
        },
    )
    body.addView(tableHeader, LinearLayout.LayoutParams(-1, dp(34)))
    val tableRow = row().apply { setPadding(dp(16), 0, dp(16), 0) }
    data.tables.forEach { table ->
        fun switchTable() {
            sheet.dismiss()
            selectedWeek = 0
            vm.change { setting("currentTable", table.id.toString()) }
        }
        val tile =
            column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { switchTable() }
            }
        val selected = table.id == data.table.id
        val image =
            ImageView(this).apply {
                setImageResource(R.drawable.ic_lucide_calendar_days)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setColorFilter(if (selected) Color.WHITE else ink(0xff4c609b.toInt()))
                background =
                    rounded(
                        if (selected) 0xff4c609b.toInt() else 0xffdedff0.toInt(),
                        dp(24).toFloat(),
                    )
                isSelected = selected
                contentDescription =
                    if (selected) "当前课表 ${table.name}，课表设置" else "切换课表 ${table.name}"
                setOnClickListener {
                    if (selected) {
                        sheet.dismiss()
                        navigate("tableSettings")
                    } else switchTable()
                }
            }
        tile.addView(image, LinearLayout.LayoutParams(dp(48), dp(48)))
        tile.addView(
            text(table.name, 10f, ink(Color.BLACK)).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(dp(48), dp(16)).apply { topMargin = dp(8) },
        )
        tableRow.addView(tile, LinearLayout.LayoutParams(dp(64), dp(72)))
    }
    body.addView(
        InsetHorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tableRow)
        },
        LinearLayout.LayoutParams(-1, dp(72)),
    )
    body.addView(View(this), LinearLayout.LayoutParams(-1, dp(32)))
    data class Entry(val label: String, val destination: String, val icon: Int, val color: Int)
    val entries =
        listOf(
            Entry("上课时间", "times", R.drawable.ic_twotone_access_time_24, 0xff42a5f5.toInt()),
            Entry("课表设置", "tableSettings", R.drawable.ic_outline_tune_24, 0xffffa726.toInt()),
            Entry("已添课程", "courses", R.drawable.ic_twotone_class_24, 0xff66bb6a.toInt()),
            Entry("常见问题", "help", R.drawable.ic_outline_help_outline_24, 0xffef5350.toInt()),
            Entry("关于", "about", R.drawable.ic_outline_info_24, 0xffec407a.toInt()),
            Entry("全局设置", "settings", R.drawable.ic_outline_settings_24, 0xff5c6bc0.toInt()),
            Entry("返回本周", "currentWeek", R.drawable.ic_lucide_calendar_days, 0xff4c8fd4.toInt()),
            Entry("备份导出", "export", R.drawable.ic_outline_share1_24, 0xffa176c6.toInt()),
        )
    entries.chunked(4).forEach { group ->
        val row = row()
        group.forEach { entry ->
            val cell =
                column().apply {
                    gravity = Gravity.CENTER
                    setOnClickListener {
                        sheet.dismiss()
                        when (entry.destination) {
                            "currentWeek" -> {
                                selectedWeek =
                                    com.itimetable.lab.domain.Rules.week(data.table.startDate)
                                        .coerceIn(1, data.table.maxWeek)
                                render()
                            }
                            "export" -> showExport()
                            else -> navigate(entry.destination)
                        }
                    }
                }
            cell.addView(
                ImageView(this).apply {
                    setImageResource(entry.icon)
                    setColorFilter(entry.color)
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                },
                LinearLayout.LayoutParams(dp(32), dp(32)),
            )
            cell.addView(
                text(tr(entry.label), 10f, ink(Color.BLACK)).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, dp(18)),
            )
            row.addView(cell, LinearLayout.LayoutParams(0, dp(64), 1f))
        }
        repeat(4 - group.size) { row.addView(View(this), LinearLayout.LayoutParams(0, dp(64), 1f)) }
        body.addView(row)
    }
    applyGlassSheet(sheet, body)
    sheet.setOnDismissListener { if (screen == "schedule") render() }
    sheet.show()
}
