package com.wakeup.lab.ui

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.wakeup.lab.R
import com.wakeup.lab.domain.Style

internal fun MainActivity.applyTimetableBackground(view: View, style: Style) {
    if (darkTheme() && style.background.isBlank())
        view.background =
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff30384f.toInt(), 0xff172236.toInt()),
            )
    else view.setBackgroundResource(R.drawable.main_gradient_background)
    if (style.background.startsWith("#"))
        runCatching { view.setBackgroundColor(Color.parseColor(style.background)) }
    else if (style.background.isNotBlank())
        runCatching {
            contentResolver.openInputStream(Uri.parse(style.background))?.use {
                view.background = Drawable.createFromStream(it, "background")
            }
        }
}

private fun MainActivity.setSolidBackground(enabled: Boolean) {
    val table = data.table
    val style = data.style.copy()
    val prefs = data.settings
    vm.change {
        if (enabled) {
            if (style.background.isNotBlank() && !style.background.startsWith("#"))
                setting("wallpaper.${table.id}", style.background)
            style.background = prefs["solidColor.${table.id}"] ?: "#FFFFFF"
        } else {
            if (style.background.startsWith("#"))
                setting("solidColor.${table.id}", style.background)
            style.background = prefs["wallpaper.${table.id}"].orEmpty()
        }
        dao.update(table.copy(styleJson = gson.toJson(style)))
    }
}

internal fun MainActivity.showAppearance() {
    val body = insetPage("课表外观")
    val s = data.style
    val table = data.table
    body.section("课表预览")
    val preview =
        object : FrameLayout(this) {
                override fun onInterceptTouchEvent(event: MotionEvent) = true

                override fun onTouchEvent(event: MotionEvent) = false
            }
            .apply {
                tag = "appearance_preview"
                applyTimetableBackground(this, s)
                addView(
                    ScheduleView(
                        this@showAppearance,
                        data,
                        selectedWeek,
                        {},
                        { _, _ -> },
                        {},
                        false,
                    ),
                    FrameLayout.LayoutParams(-1, -1),
                )
            }
    body.addView(preview, LinearLayout.LayoutParams(-1, dp(225)))
    body.section("整体界面")
    val solid = s.background.startsWith("#")
    body.toggle("使用纯色背景", solid) { setSolidBackground(it) }
    if (solid)
        body.colorSetting(
            "背景颜色",
            runCatching { Color.parseColor(s.background) }.getOrDefault(Color.WHITE),
        ) { color ->
            val hex = "#%06X".format(color and 0xffffff)
            val current = data.table
            val style = data.style.copy(background = hex)
            vm.change {
                setting("solidColor.${current.id}", hex)
                dao.update(current.copy(styleJson = gson.toJson(style)))
            }
        }
    body
        .setting("背景图片", value = if (!solid && s.background.isNotBlank()) "已选择图片" else "长按恢复默认") {
            chooseBackground.launch(arrayOf("image/*"))
        }
        .setOnLongClickListener {
            saveStyle { background = "" }
            toast("已恢复默认背景")
            true
        }
    body.colorSetting("表头颜色", s.textColor) { saveStyle { textColor = it } }
    body.toggle("显示网格辅助线", s.showGrid) { saveStyle { showGrid = it } }
    body.toggle("节数栏显示时间", s.showTimeBar) { saveStyle { showTimeBar = it } }
    body.toggle("显示周六", s.showSat) { saveStyle { showSat = it } }
    body.toggle("显示周日", s.showSun) { saveStyle { showSun = it } }
    body.toggle("周日为每周第一天", s.sundayFirst) { saveStyle { sundayFirst = it } }
    body.section("课程卡片")
    body.colorSetting("课程文字颜色", s.courseTextColor) { saveStyle { courseTextColor = it } }
    body.colorSetting("格子边框颜色", s.strokeColor) { saveStyle { strokeColor = it } }
    body.setting("课程字体大小", value = "${s.itemTextSize} sp") {
        number("课程字体大小", s.itemTextSize, 8, 32) { n -> saveStyle { itemTextSize = n } }
    }
    body.setting("日期字体大小", value = "${s.headerTextSize} sp") {
        number("日期字体大小", s.headerTextSize, 8, 24) { n -> saveStyle { headerTextSize = n } }
    }
    body.setting("课程格子高度", value = "${s.itemHeight} dp") {
        number("课程格子高度", s.itemHeight, 24, 200) { n -> saveStyle { itemHeight = n } }
    }
    body.setting("课程格子圆角", value = "${s.radius} dp") {
        number("课程格子圆角", s.radius, 0, 32) { n -> saveStyle { radius = n } }
    }
    body.setting("课程格子透明度", value = "${s.itemAlpha}%") {
        number("课程格子透明度", s.itemAlpha, 0, 100) { n -> saveStyle { itemAlpha = n } }
    }
    body.toggle("课程文字颜色叠加格子颜色", s.textColorCompose) { saveStyle { textColorCompose = it } }
    body.toggle("边框使用格子颜色", s.strokeColorCompose) { saveStyle { strokeColorCompose = it } }
    body.toggle("格子使用虚线边框", s.useDottedLine) { saveStyle { useDottedLine = it } }
    body.toggle("课程文字水平居中", s.itemCenterHorizontal) { saveStyle { itemCenterHorizontal = it } }
    body.toggle("课程文字垂直居中", s.itemCenterVertical) { saveStyle { itemCenterVertical = it } }
    body.section("显示内容")
    body.courseVisibility(this)
    body.toggle("显示授课老师", s.showTeacher) { saveStyle { showTeacher = it } }
    body.toggle("显示上课地点", s.showLocation) { saveStyle { showLocation = it } }
    body.toggle("显示上课时间", s.showTime) { saveStyle { showTime = it } }
    body.section("界面效果")
    body.setting("液态玻璃与动态效果") { navigate("glassSettings") }
    body.setting("恢复默认外观") {
        LabDialogBuilder(this)
            .setTitle("恢复默认外观？")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复") { _, _ ->
                vm.change {
                    dao.update(table.copy(styleJson = gson.toJson(Style())))
                    removeSetting("solidColor.${table.id}")
                    removeSetting("wallpaper.${table.id}")
                }
            }
            .show()
    }
}
