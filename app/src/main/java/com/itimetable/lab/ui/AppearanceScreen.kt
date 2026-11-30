package com.itimetable.lab.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.itimetable.lab.R
import com.itimetable.lab.domain.Style
import com.itimetable.lab.domain.applyCardAppearance
import com.itimetable.lab.domain.applyRecommendedCardAppearance

internal fun MainActivity.applyTimetableBackground(view: View, style: Style) {
    wallpaperLoader.cancel(view)
    if (darkTheme())
        view.background =
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff30384f.toInt(), 0xff172236.toInt()),
            )
    else view.setBackgroundResource(R.drawable.main_gradient_background)
    if (style.background.startsWith("#"))
        runCatching { view.setBackgroundColor(Color.parseColor(style.background)) }
    else if (style.background.isNotBlank())
        wallpaperLoader.apply(
            view,
            style.background,
            com.itimetable.lab.domain.WallpaperFraming(
                style.wallpaperX,
                style.wallpaperY,
                style.wallpaperZoom,
            ),
        )
}

private fun MainActivity.setSolidBackground(enabled: Boolean) {
    val table = data.table
    vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
        val style = style(dao.table(table.id) ?: error("课表已被删除"))
        val prefs = settings()
        if (enabled) {
            if (style.background.isNotBlank() && !style.background.startsWith("#"))
                setting("wallpaper.${table.id}", style.background)
            style.background = prefs["solidColor.${table.id}"] ?: "#FFFFFF"
        } else {
            if (style.background.startsWith("#"))
                setting("solidColor.${table.id}", style.background)
            style.background = prefs["wallpaper.${table.id}"].orEmpty()
        }
        updateStyle(table.id) { background = style.background }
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
    body.section("背景与表头")
    val solid = s.background.startsWith("#")
    body.toggle("使用纯色背景", solid) { setSolidBackground(it) }
    if (solid)
        body.colorSetting(
            "背景颜色",
            runCatching { Color.parseColor(s.background) }.getOrDefault(Color.WHITE),
        ) { color ->
            val hex = "#%06X".format(color and 0xffffff)
            val tableId = data.table.id
            vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
                setting("solidColor.$tableId", hex)
                updateStyle(tableId) { background = hex }
            }
        }
    body
        .setting("背景图片", value = if (!solid && s.background.isNotBlank()) "已选择图片" else "长按恢复默认") {
            chooseBackground.launch(
                androidx.activity.result.PickVisualMediaRequest(
                    androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
                        .ImageOnly
                )
            )
        }
        .setOnLongClickListener {
            saveStyle { background = Style().background }
            toast("已恢复默认背景")
            true
        }
    if (!solid && s.background.isNotBlank())
        body.setting("调整图片取景", "拖动位置，双指缩放；始终保持照片比例") {
            editWallpaper(android.net.Uri.parse(s.background), true)
        }
    body.colorSetting("表头颜色", s.textColor) { saveStyle { textColor = it } }
    body.setting("日期字体大小", value = "${s.headerTextSize} sp") {
        number("日期字体大小", s.headerTextSize, 8, 24) { n -> saveStyle { headerTextSize = n } }
    }
    body.section("课程卡片尺寸")
    body.setting("课程格子高度", value = "${s.itemHeight} dp") {
        number("课程格子高度", s.itemHeight, 24, 200) { n -> saveStyle { itemHeight = n } }
    }
    body.setting("课程格子圆角", value = "${s.radius} dp") {
        number("课程格子圆角", s.radius, 0, 32) { n -> saveStyle { radius = n } }
    }
    body.setting("课程格子不透明度", value = "${s.itemAlpha}%") {
        number("课程格子不透明度", s.itemAlpha, 0, 100) { n -> saveStyle { itemAlpha = n } }
    }
    body.section("课程文字")
    body.setting("课程字体大小", value = "${s.itemTextSize} sp") {
        number("课程字体大小", s.itemTextSize, 8, 32) { n -> saveStyle { itemTextSize = n } }
    }
    body.colorSetting("课程文字颜色", s.courseTextColor) { saveStyle { courseTextColor = it } }
    body.toggle("课程文字颜色叠加格子颜色", s.textColorCompose) { saveStyle { textColorCompose = it } }
    body.toggle("课程文字水平居中", s.itemCenterHorizontal) { saveStyle { itemCenterHorizontal = it } }
    body.toggle("课程文字垂直居中", s.itemCenterVertical) { saveStyle { itemCenterVertical = it } }
    body.section("卡片边框")
    body.colorSetting("格子边框颜色", s.strokeColor) { saveStyle { strokeColor = it } }
    body.toggle("边框使用格子颜色", s.strokeColorCompose) { saveStyle { strokeColorCompose = it } }
    body.toggle("格子使用虚线边框", s.useDottedLine) { saveStyle { useDottedLine = it } }
    body.section("显示内容与默认值")
    body.setting("课程显示", "日期列、课程信息与非本周课程可见性") { navigate("scheduleDisplay") }
    body.setting("应用推荐参数", "高度 63 · 圆角 6 · 不透明度 75% · 字号 13，保留背景和配色") {
        saveStyle { applyRecommendedCardAppearance() }
    }
    val before = data.settings["appearanceBefore140.${table.id}"]
    if (before != null)
        body.setting("撤销本次推荐参数", "恢复升级前的卡片参数，保留当前背景和配色") {
            val original =
                runCatching { vm.repository.gson.fromJson(before, Style::class.java) }.getOrNull()
            if (original != null) {
                val id = table.id
                vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
                    updateStyle(id) { applyCardAppearance(original) }
                    removeSetting("appearanceBefore140.$id")
                }
            }
        }
    body.setting("恢复默认外观") {
        LabDialogBuilder(this)
            .setTitle("恢复默认外观？")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复") { _, _ ->
                vm.change(com.itimetable.lab.integration.RefreshScope.WIDGETS) {
                    dao.table(table.id)?.let {
                        dao.update(it.copy(styleJson = gson.toJson(Style())))
                    }
                    removeSetting("solidColor.${table.id}")
                    removeSetting("wallpaper.${table.id}")
                }
            }
            .show()
    }
}
