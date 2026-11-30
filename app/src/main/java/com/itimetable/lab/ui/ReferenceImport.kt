package com.itimetable.lab.ui

import android.view.View
import android.widget.*
import androidx.appcompat.widget.PopupMenu
import com.google.android.material.checkbox.MaterialCheckBox
import com.itimetable.lab.R

internal fun MainActivity.showImportMenu(anchor: View) {
    if (glassEnabled()) {
        showGlassMenu(anchor, listOf("智能导入", "从教务导入", "从文件导入", "从分享口令")) { selected ->
            when (selected) {
                0 -> startSmartImport()
                1 -> navigate("schools")
                2 ->
                    showGlassMenu(anchor, listOf("从 CSV", "从 HTML", "从备份")) { index ->
                        importMode = listOf("csv", "html", "backup")[index]
                        navigate("fileImport")
                    }
                3 -> editTextDialog("分享口令", "", true) { importShareCode(it) }
            }
        }
        return
    }
    val popup = PopupMenu(this, anchor)
    popup.menu.add("智能导入").setIcon(R.drawable.ic_lucide_scan_text).setOnMenuItemClickListener {
        startSmartImport()
        true
    }
    popup.menu.add("从教务导入").setIcon(R.drawable.ic_twotone_school_24).setOnMenuItemClickListener {
        navigate("schools")
        true
    }
    val files = popup.menu.addSubMenu("从文件导入").setIcon(R.drawable.ic_twotone_insert_drive_file_24)
    listOf("从 CSV" to "csv", "从 HTML" to "html", "从备份" to "backup").forEach { (label, mode) ->
        files.add(label).setOnMenuItemClickListener {
            importMode = mode
            navigate("fileImport")
            true
        }
    }
    popup.menu.add("从分享口令").setIcon(R.drawable.ic_twotone_code_24).setOnMenuItemClickListener {
        editTextDialog("分享口令", "", true) { importShareCode(it) }
        true
    }
    popup.setForceShowIcon(true)
    popup.show()
}

internal fun MainActivity.showReferenceImport() {
    val body =
        page(
            when (importMode) {
                "csv" -> "从 CSV 导入"
                "html" -> "从 HTML 导入"
                else -> "从备份导入"
            }
        )
    body.section("准备文件")
    val description =
        when (importMode) {
            "csv" -> "按照课程模板填写课程名称、星期、节次、教师、教室和周数，再另存为 CSV。导入前可核对预览。"
            "html" -> "在教务系统课表页面保存 HTML 文件，文件应包含课程文字、节次和周数。登录页面或图片无法解析。"
            else -> "选择课表备份文件，恢复课程、作息时间和课表配置。导入前请核对预览。"
        }
    body.setting("导入说明", description)
    if (importMode == "csv") {
        body
            .setting("获取 CSV 模板") {
                pendingFilename = "课表模板.csv"
                pendingExport = "\uFEFF课程名称,星期,开始节数,结束节数,老师,地点,周数\r\n高等数学,1,1,2,张老师,教学楼101,1-16\r\n"
                createFile.launch(pendingFilename)
            }
            .id = R.id.tv_template
        body.setting("查看 CSV 导入教程") { message("CSV 导入教程", description + "含逗号的单元格请用双引号包围。") }.id =
            R.id.tv_guide
    }
    if (importMode == "html") {
        body.setting("查看 HTML 导入教程") { message("HTML 导入教程", description) }.id = R.id.tv_way
        body
            .setting("教务类型", value = "自动识别") {
                select("选择教务类型", listOf("自动识别", "正方", "强智", "青果", "树维", "URP")) { i ->
                    schoolType = listOf("auto", "zf", "qz", "kingo_new", "shuwei_new", "urp")[i]
                    body.findViewById<LinearLayout>(R.id.tv_type)?.let {
                        (it.getChildAt(1) as? TextView)?.text =
                            listOf("自动识别", "正方", "强智", "青果", "树维", "URP")[i]
                    }
                }
            }
            .id = R.id.tv_type
    }
    body.section("选择文件")
    val check =
        com.google.android.material.checkbox.MaterialCheckBox(this).apply {
            id = R.id.checkbox
            text = "我已阅读导入说明"
            buttonTintList = android.content.res.ColorStateList.valueOf(IOS_ACCENT)
        }
    body.addView(check)
    body.addView(
        button(
                when (importMode) {
                    "csv" -> "选择 CSV 文件"
                    "html" -> "选择 HTML 文件"
                    else -> "选择备份文件"
                }
            ) {
                if (!check.isChecked) toast("请先仔细阅读并勾选说明") else chooseFile.launch(arrayOf("*/*"))
            }
            .apply { id = R.id.tv_self },
        LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(12) },
    )
}
