package com.itimetable.lab.ui

import android.widget.LinearLayout
import com.itimetable.lab.BuildConfig
import com.itimetable.lab.R

internal fun MainActivity.showSettings() {
    val body = insetPage("设置")
    val content = column().apply { tag = "settings_content" }
    body.addView(content, LinearLayout.LayoutParams(-1, -2))
    body.setPadding(body.paddingLeft, body.paddingTop, body.paddingRight, dp(90))
    populateSettings(content)
    if (settingsQuery.isNotBlank()) updateSettingsSearchResults()
}

internal fun MainActivity.populateSettings(body: LinearLayout) {
    body.section("课表")
    body.insetEntry("当前课表", R.drawable.ic_twotone_event_note_24, data.table.name) {
        navigate("tableSettings")
    }
    body.insetEntry("课表管理", R.drawable.ic_twotone_class_24) { navigate("tables") }
    body.section("智能体验")
    body.insetEntry("课表助手", R.drawable.ic_lucide_sparkles, "问安排、找空闲、记日程") { navigate("assistant") }
    body.insetEntry("智能服务", R.drawable.ic_lucide_scan_text, "DeepSeek 与隐私") {
        navigate("aiSettings")
    }
    addAgendaManagement(body)
    body.section("显示与提醒")
    body.insetEntry("外观与显示", R.drawable.ic_outline_tune_24) { navigate("appearanceHub") }
    body.insetEntry("桌面小组件", R.drawable.ic_twotone_class_24) { navigate("widget") }
    body.insetEntry("提醒设置", R.drawable.ic_agenda_alarm) { navigate("remindersHub") }
    body.section("数据与工具")
    body.insetEntry("导入、备份与导出", R.drawable.ic_twotone_download_24) { navigate("dataHub") }
    body.insetEntry("课程工具", R.drawable.ic_outline_tune_24) { navigate("advanced") }
    body.section("应用")
    body.insetEntry("通用设置", R.drawable.ic_outline_settings_24) { navigate("generalSettings") }
    body.insetEntry("常见问题", R.drawable.ic_outline_help_outline_24) { navigate("help") }
    body.insetEntry("关于 iTimeTable", R.drawable.ic_outline_info_24, BuildConfig.VERSION_NAME) {
        navigate("about")
    }
}

internal fun MainActivity.showAppearanceHub() {
    val body = insetPage("外观与显示")
    body.section("课表")
    body.insetEntry("课表外观", R.drawable.ic_outline_tune_24) { navigate("appearance") }
    body.insetEntry("课程显示", R.drawable.ic_twotone_class_24) { navigate("scheduleDisplay") }
    body.toggle("合并日程与课程", data.settings["mergeAgendaCourses"] == "true", "在课表与课程组件中显示日程；默认关闭") {
        setOption("mergeAgendaCourses", it.toString())
    }
    body.section("应用界面")
    body.insetEntry("显示主题", R.drawable.ic_outline_settings_24, data.settings["theme"] ?: "跟随系统") {
        showThemePicker()
    }
    body.insetEntry("液态玻璃与动态效果", R.drawable.ic_twotone_edit_calendar_24) {
        navigate("glassSettings")
    }
}

internal fun MainActivity.showRemindersHub() {
    val body = insetPage("提醒设置")
    body.section("提醒对象")
    body.insetEntry("课程提醒", R.drawable.ic_twotone_access_time_24) { navigate("reminderSettings") }
    body.insetEntry("日程提醒与权限", R.drawable.ic_agenda_alarm) { showAgendaPermissions() }
    body.section("共用设置")
    body.insetEntry("提醒声音与震感", R.drawable.ic_agenda_alarm) { navigate("reminderFeedback") }
}

internal fun MainActivity.showDataHub() {
    val body = insetPage("导入、备份与导出")
    body.section("导入")
    body.insetEntry("教务与文件导入", R.drawable.ic_twotone_download_24) { openGlassTab("import") }
    body.section("备份与分享")
    body.insetEntry("备份与导出", R.drawable.ic_outline_share1_24) { showExport() }
}

internal fun MainActivity.showScheduleDisplay() {
    val body = insetPage("课程显示")
    val s = data.style
    body.section("课表可见性")
    body.courseVisibility(this)
    body.section("日期与节次")
    body.toggle("显示周六", s.showSat) { saveStyle { showSat = it } }
    body.toggle("显示周日", s.showSun) { saveStyle { showSun = it } }
    body.toggle("周日为每周第一天", s.sundayFirst) { saveStyle { sundayFirst = it } }
    body.toggle("节数栏显示时间", s.showTimeBar) { saveStyle { showTimeBar = it } }
    body.toggle("显示网格辅助线", s.showGrid) { saveStyle { showGrid = it } }
    body.section("课程信息")
    body.toggle("显示授课老师", s.showTeacher) { saveStyle { showTeacher = it } }
    body.toggle("显示上课地点", s.showLocation) { saveStyle { showLocation = it } }
    body.toggle("格子内显示上课时间", s.showTime) { saveStyle { showTime = it } }
    body.section("滚动与空白页")
    body.toggle("课表下方增加留白区域", data.settings["bottomSpace"] == "true", "可将底部课程滑动至屏幕中间") {
        setOption("bottomSpace", it.toString())
    }
    body.toggle("显示自定义空课表图片", data.settings["showEmpty"] == "true", "未选择图片时只显示渐变背景") {
        setOption("showEmpty", it.toString())
    }
    body.setting("自定义空课表图片") {
        select("空视图图片", listOf("选择图片", "恢复默认")) { choice ->
            if (choice == 0)
                chooseEmptyImage.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
                            .ImageOnly
                    )
                )
            else setOption("emptyImage", "")
        }
    }
}

internal fun LinearLayout.courseVisibility(owner: MainActivity) {
    val style = owner.data.style
    toggle("显示非本周课程", style.showOtherWeekCourse, "关闭后，只显示当前所选周有课的课程") {
        owner.saveStyle { showOtherWeekCourse = it }
    }
    if (style.showOtherWeekCourse)
        setting("非本周课程不透明比", "相对于本周课程的不透明度", value = "${style.otherWeekCourseAlpha}%") {
            owner.number("非本周课程不透明比", style.otherWeekCourseAlpha, 0, 100) { value ->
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
    if (android.os.Build.VERSION.SDK_INT >= 31)
        body.toggle(
            "根据壁纸应用动态配色",
            getSharedPreferences("appearance", 0).getBoolean("dynamicColors", false),
        ) {
            getSharedPreferences("appearance", 0).edit().putBoolean("dynamicColors", it).apply()
            recreate()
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
    body.section("语言")
    compactOption(compactGroup(body), "语言", prefs["language"] ?: "跟随系统") { anchor ->
        choiceMenu(
            anchor,
            languages.map { it.second },
            languages.indexOfFirst { it.second == prefs["language"] },
        ) { i ->
            vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
                setting("language", languages[i].second)
                setting("languageCode", languages[i].first)
            }
        }
    }
    body.section("版本与项目")
    body.setting("检查更新", value = "GitHub Releases") {
        startActivity(
            android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://github.com/Lucky-yeyojun/iTimeTable/releases/latest"),
            )
        )
    }
    body.setting("版本信息", value = BuildConfig.VERSION_NAME) {
        message("版本信息", "iTimeTable ${BuildConfig.VERSION_NAME}。通过本项目生成的安装包更新。")
    }
    body.section("存储与隐私")
    body.setting("清除内置浏览器缓存", "只清除网页缓存，保留课程与课表设置") {
        android.webkit.WebView(this).apply {
            clearCache(true)
            destroy()
        }
        toast("已清除缓存")
    }
    body.setting("隐私政策") {
        message("隐私政策", "课程和外观数据保存在设备本地。学校登录在内置浏览器中完成；仅在你选择导入后读取当前页面。导出位置由你选择；在线分享仅在你主动操作后上传课表。")
    }
}
