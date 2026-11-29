package com.itimetable.lab.ui

import android.content.*
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.gson.JsonParser
import com.itimetable.lab.domain.Transfer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.*

internal fun MainActivity.showExportMenu(anchor: View) {
    clearGridSelection()
    if (glassEnabled()) {
        showGlassMenu(anchor, listOf("导出为备份", "导出为日历文件", "分享App", "在线分享课表")) { index ->
            when (index) {
                0 -> exportSchedule(false)
                1 -> exportSchedule(true)
                2 -> shareApp()
                3 -> confirmOnlineShare()
            }
        }
        return
    }
    val popup = PopupMenu(this, anchor)
    listOf("导出为备份", "导出为日历文件", "分享App", "在线分享课表").forEachIndexed { index, label ->
        popup.menu.add(label).setOnMenuItemClickListener {
            when (index) {
                0 -> exportSchedule(false)
                1 -> exportSchedule(true)
                2 -> shareApp()
                3 -> confirmOnlineShare()
            }
            true
        }
    }
    popup.show()
}

private fun MainActivity.exportSchedule(calendar: Boolean) {
    runCatching {
            pendingExport =
                if (calendar) Transfer.ical(currentExport()) else Transfer.backup(currentExport())
            pendingFilename =
                data.table.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") +
                    if (calendar) ".ics" else ".itimetable_schedule"
            createFile.launch(pendingFilename)
        }
        .onFailure { error(it) }
}

private fun MainActivity.shareApp() {
    lifecycleScope.launch {
        runCatching {
                val file =
                    withContext(Dispatchers.IO) {
                        File(cacheDir, "exports").mkdirs()
                        File(cacheDir, "exports/iTimeTable.apk").also {
                            File(applicationInfo.sourceDir).copyTo(it, overwrite = true)
                        }
                    }
                val uri = FileProvider.getUriForFile(this@shareApp, "$packageName.files", file)
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND)
                            .setType("application/vnd.android.package-archive")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        "分享App",
                    )
                )
            }
            .onFailure { error(it) }
    }
}

private fun MainActivity.confirmOnlineShare() {
    LabDialogBuilder(this)
        .setTitle("在线分享课表")
        .setMessage("将当前课表上传到第三方分享服务并生成口令。课程名称、教师和地点会包含在分享内容中。")
        .setNegativeButton("取消", null)
        .setPositiveButton("生成分享口令") { _, _ ->
            val backup = Transfer.backup(currentExport())
            lifecycleScope.launch {
                toast("正在生成分享口令")
                runCatching {
                        withContext(Dispatchers.IO) {
                            val connection =
                                URL(com.itimetable.lab.domain.compatibilityShareEndpoint("/share_schedule")).openConnection()
                                    as HttpURLConnection
                            try {
                                connection.requestMethod = "POST"
                                connection.connectTimeout = 15000
                                connection.readTimeout = 15000
                                connection.doOutput = true
                                connection.setRequestProperty("version", "255")
                                connection.setRequestProperty(
                                    "Content-Type",
                                    "application/x-www-form-urlencoded; charset=UTF-8",
                                )
                                connection.outputStream.use {
                                    it.write(
                                        ("schedule=" + URLEncoder.encode(backup, "UTF-8"))
                                            .toByteArray(Charsets.UTF_8)
                                    )
                                }
                                require(connection.responseCode == 200) {
                                    "分享服务返回 ${connection.responseCode}"
                                }
                                val bytes = connection.inputStream.use { it.readBytes() }
                                require(bytes.size < 2_000_000) { "分享服务返回内容过大" }
                                val json =
                                    JsonParser.parseString(bytes.toString(Charsets.UTF_8))
                                        .asJsonObject
                                require(json.get("status")?.asString == "1") {
                                    json.get("message")?.asString ?: "分享失败"
                                }
                                json.get("data")?.asString?.takeIf { it.isNotBlank() }
                                    ?: error("分享服务未返回口令")
                            } finally {
                                connection.disconnect()
                            }
                        }
                    }
                    .onSuccess { key ->
                        val text = "这是来自「iTimeTable」的课表分享，分享口令为「$key」"
                        LabDialogBuilder(this@confirmOnlineShare)
                            .setTitle("分享口令")
                            .setMessage(text)
                            .setNegativeButton("关闭", null)
                            .setPositiveButton("复制") { _, _ ->
                                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                    .setPrimaryClip(ClipData.newPlainText("课表分享", text))
                                toast("已复制分享口令")
                            }
                            .show()
                    }
                    .onFailure { error(it) }
            }
        }
        .show()
}
