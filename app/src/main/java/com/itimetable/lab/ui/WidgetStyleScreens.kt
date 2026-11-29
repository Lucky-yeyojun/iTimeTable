package com.itimetable.lab.ui

import android.graphics.Color
import android.widget.ImageView
import android.widget.LinearLayout
import com.itimetable.lab.domain.Style
import com.itimetable.lab.integration.WidgetStyles
import com.itimetable.lab.integration.Widgets

internal fun MainActivity.showWidgetStyle() {
    val kind = widgetStyleKind
    if (kind == "week") {
        val body = page("周课表组件外观")
        body.addView(text("周课表组件跟随所绑定课表的配色、圆角、字号和显示选项。大小变化时优先显示课程名称。", 14f))
        body.addView(
            ImageView(this).apply {
                setImageBitmap(Widgets.render(data, 0))
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(-1, dp(280)),
        )
        body.setting("修改当前课表外观") { navigate("appearance") }
        body.setting("修改课程显示") { navigate("scheduleDisplay") }
        return
    }
    val style = WidgetStyles.get(data.settings, kind)
    fun save(change: Style.() -> Unit) =
        vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
            val latest = WidgetStyles.get(settings(), kind).copy().apply(change)
            setting("widgetStyle.$kind", gson.toJson(latest))
        }
    val body =
        page(if (kind == "week") "周视图小部件样式" else if (kind == "courseDay") "日视图小部件样式" else "厂商组件样式")
            .apply { setPadding(dp(16), dp(4), dp(16), dp(32)) }
    if (kind in listOf("miui", "honor")) {
        body.section("${if (kind == "miui") "MIUI" else "荣耀"} 组件配置预览")
        body.addView(text("可保存和预览样式；当前系统没有对应厂商卡片宿主。", 14f))
    }
    body.section("预览")
    body.addView(
        ImageView(this).apply {
            setImageBitmap(Widgets.render(data.copy(style = style), if (kind == "week") 0 else 1))
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
        },
        LinearLayout.LayoutParams(-1, dp(260)),
    )
    body.section("外观")
    body.setting("小部件背景颜色", value = style.background.ifBlank { "默认" }) {
        showColors { color -> save { background = color } }
    }
    body.setting("课程字体大小", value = "${style.itemTextSize} sp") {
        number(
            "课程字体大小",
            style.itemTextSize,
            if (kind == "week") 8 else 13,
            if (kind == "week") 16 else 18,
        ) { n ->
            save { itemTextSize = n }
        }
    }
    if (kind == "week") {
        body.setting("格子高度", value = "${style.itemHeight} dp") {
            number("格子高度", style.itemHeight, 28, 72) { n -> save { itemHeight = n } }
        }
        body.setting("格子透明度", value = "${style.itemAlpha}%") {
            number("格子透明度", style.itemAlpha, 0, 100) { n -> save { itemAlpha = n } }
        }
        body.setting("格子圆角半径", value = "${style.radius} dp") {
            number("格子圆角半径", style.radius, 0, 16) { n -> save { radius = n } }
        }
    }
    body.setting("标题颜色") { showColors { color -> save { textColor = Color.parseColor(color) } } }
    body.setting("课程文字颜色") {
        showColors { color -> save { courseTextColor = Color.parseColor(color) } }
    }
    if (kind == "week")
        body.setting("格子边框颜色") {
            showColors { color -> save { strokeColor = Color.parseColor(color) } }
        }
    body.section("显示内容")
    body.toggle("显示授课老师", style.showTeacher) { save { showTeacher = it } }
    body.toggle("显示上课地点", style.showLocation) { save { showLocation = it } }
    body.toggle("显示上课时间", style.showTime) { save { showTime = it } }
    if (kind == "week") {
        body.toggle("显示周六", style.showSat) { save { showSat = it } }
        body.toggle("显示周日", style.showSun) { save { showSun = it } }
        body.toggle("周日为每周第一天", style.sundayFirst) { save { sundayFirst = it } }
        body.toggle("显示非本周课程", style.showOtherWeekCourse) { save { showOtherWeekCourse = it } }
    }
    body.section("")
    body.setting("恢复默认外观") {
        LabDialogBuilder(this)
            .setTitle("恢复默认外观？")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复") { _, _ -> setOption("widgetStyle.$kind", "") }
            .show()
    }
}
