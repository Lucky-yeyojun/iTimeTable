package com.wakeup.lab.ui

import android.view.Gravity
import android.widget.LinearLayout
import com.wakeup.lab.BuildConfig
import com.wakeup.lab.R

internal fun MainActivity.showSettings() {
    val body = insetPage("设置")
    body.section("课表与数据")
    body.insetEntry("课表数据", R.drawable.ic_twotone_event_note_24, data.table.name) {
        navigate("tableSettings")
    }
    body.insetEntry("课表管理", R.drawable.ic_twotone_class_24) { navigate("tables") }
    body.insetEntry("上课时间", R.drawable.ic_twotone_access_time_24) { navigate("times") }
    body.section("外观与显示")
    body.insetEntry("课表外观", R.drawable.ic_outline_tune_24) { navigate("appearance") }
    body.insetEntry("课程显示", R.drawable.ic_twotone_class_24) { navigate("scheduleDisplay") }
    body.insetEntry("显示主题", R.drawable.ic_outline_settings_24, data.settings["theme"] ?: "跟随系统") {
        showThemePicker()
    }
    body.insetEntry("液态玻璃与动态效果", R.drawable.ic_twotone_edit_calendar_24) {
        navigate("glassSettings")
    }
    body.section("功能")
    body.insetEntry("课程提醒", R.drawable.ic_twotone_access_time_24) { navigate("reminderSettings") }
    body.insetEntry("桌面小组件", R.drawable.ic_twotone_class_24) { navigate("widget") }
    body.insetEntry("时钟模式", R.drawable.ic_twotone_access_time_24) { navigate("clock") }
    body.insetEntry("高级功能", R.drawable.ic_outline_tune_24) { navigate("advanced") }
    body.section("通用与帮助")
    body.insetEntry("通用设置", R.drawable.ic_outline_settings_24) { navigate("generalSettings") }
    body.insetEntry("常见问题", R.drawable.ic_outline_help_outline_24) { navigate("help") }
    body.insetEntry("关于 iTimeTable", R.drawable.ic_outline_info_24, BuildConfig.VERSION_NAME) {
        navigate("about")
    }
}

internal fun MainActivity.showScheduleDisplay() {
    val body = insetPage("课程显示")
    body.section("课表可见性")
    body.courseVisibility(this)
}

internal fun LinearLayout.courseVisibility(owner: MainActivity) {
    val style = owner.data.style
    toggle("显示非本周课程", style.showOtherWeekCourse, "关闭后，只显示当前所选周有课的课程") {
        owner.saveStyle { showOtherWeekCourse = it }
    }
    if (style.showOtherWeekCourse)
        setting("非本周课程透明度", value = "${style.otherWeekCourseAlpha}%") {
            owner.number("非本周课程透明度", style.otherWeekCourseAlpha, 0, 100) { value ->
                owner.saveStyle { otherWeekCourseAlpha = value }
            }
        }
    toggle("隐藏最晚课程后的空白区域", style.hideUntimedRows, "按整张课表最后一门课的结束节次截断，保留中间空课") {
        owner.saveStyle { hideUntimedRows = it }
    }
}

internal fun MainActivity.showGlassSettings() {
    val body = insetPage("液态玻璃与动态效果")
    body.section("界面材质")
    body.toggle("液态玻璃界面", glassEnabled(), "悬浮导航、背景折射与交互高光") {
        setOption("liquidGlass", it.toString())
    }
    body.section("辅助显示")
    body.toggle("减少透明度", data.settings["reduceTransparency"] == "true", "增加玻璃遮盖，提高内容对比度") {
        setOption("reduceTransparency", it.toString())
    }
    body.toggle("减少动态效果", data.settings["reduceMotion"] == "true", "关闭弹性形变和滑动动画") {
        setOption("reduceMotion", it.toString())
    }
}

internal fun MainActivity.showGeneralSettings() {
    val body = insetPage("通用设置")
    val prefs = data.settings
    body.section("语言与显示")
    body.setting("语言", value = prefs["language"] ?: "跟随系统") {
        select("语言", languages.map { it.second }) { i ->
            vm.change {
                setting("language", languages[i].second)
                setting("languageCode", languages[i].first)
            }
        }
    }
    body.toggle("课表下方增加留白区域", prefs["bottomSpace"] == "true", "可将底部课程滑动至屏幕中间") {
        setOption("bottomSpace", it.toString())
    }
    body.toggle("显示空视图图片", prefs["showEmpty"] != "false") { setOption("showEmpty", it.toString()) }
    body.toggle("提示时间表配置错误", prefs["timeWarnings"] != "false") {
        setOption("timeWarnings", it.toString())
    }
    body.section("应用")
    body.toggle("自动检查更新", prefs["autoUpdate"] != "false") { setOption("autoUpdate", it.toString()) }
    body.setting("版本信息", value = BuildConfig.VERSION_NAME) {
        message("版本信息", "iTimeTable ${BuildConfig.VERSION_NAME}。通过本项目生成的安装包更新。")
    }
    body.setting("清除内置浏览器缓存") {
        android.webkit.WebView(this).apply {
            clearCache(true)
            destroy()
        }
        toast("已清除缓存")
    }
    body.section("隐私")
    body.setting("隐私政策") {
        message("隐私政策", "课程和外观数据保存在设备本地。学校登录在内置浏览器中完成；仅在你选择导入后读取当前页面。导出位置由你选择；在线分享仅在你主动操作后上传课表。")
    }
}

internal fun MainActivity.showAgendaPlaceholder() {
    val body = page("日程")
    body.addView(
        text("日程功能筹备中", 15f, 0xff858992.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(130), 0, 0)
        },
        LinearLayout.LayoutParams(-1, -2),
    )
}
