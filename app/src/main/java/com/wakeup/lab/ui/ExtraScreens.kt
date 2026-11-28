package com.wakeup.lab.ui

import android.appwidget.AppWidgetManager
import android.content.*
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import androidx.lifecycle.lifecycleScope
import com.google.gson.JsonParser
import com.wakeup.lab.BuildConfig
import com.wakeup.lab.domain.*
import com.wakeup.lab.integration.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

internal fun MainActivity.fetchShareCode(key: String) {
    toast("正在读取分享课表")
    lifecycleScope.launch {
        runCatching {
                withContext(Dispatchers.IO) {
                    val url =
                        URL(
                            "https://i.wakeup.fun/share_schedule/get?key=" +
                                URLEncoder.encode(key, "UTF-8")
                        )
                    val connection = url.openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 15000
                        connection.readTimeout = 15000
                        connection.setRequestProperty("version", "255")
                        require(connection.responseCode == 200) {
                            "分享服务返回 ${connection.responseCode}"
                        }
                        val raw = connection.inputStream.bufferedReader().use { it.readText() }
                        val json = JsonParser.parseString(raw).asJsonObject
                        require(json.get("status")?.asString == "1") {
                            json.get("message")?.asString ?: "口令读取失败"
                        }
                        val content =
                            json.get("data")?.takeUnless { it.isJsonNull }?.asString.orEmpty()
                        require(content.isNotBlank()) { "口令可能已过期" }
                        Transfer.readBackup(content)
                    } finally {
                        connection.disconnect()
                    }
                }
            }
            .onSuccess { previewImport(it) }
            .onFailure { message("导入未完成", it.message ?: "请检查网络连接") }
    }
}

internal fun MainActivity.showClock() {
    root.setBackgroundColor(Color.BLACK)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    val back =
        button("返回课表") {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            back()
        }
    root.addView(back)
    val body = column().apply { gravity = Gravity.CENTER }
    root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
    val time =
        text("", 72f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            typeface =
                android.graphics.Typeface.create(
                    "sans-serif-light",
                    android.graphics.Typeface.NORMAL,
                )
        }
    val date = text("", 20f, 0xffb0b5c7.toInt()).apply { gravity = Gravity.CENTER }
    val next =
        text("", 22f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(40), dp(16), 0)
        }
    body.addView(time)
    body.addView(date)
    body.addView(next)
    val options = row()
    options.addView(
        button("显示秒数") {
            setOption("clockSeconds", (data.settings["clockSeconds"] != "true").toString())
        },
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    options.addView(
        button("12 / 24 小时") {
            setOption("clock12", (data.settings["clock12"] != "true").toString())
        },
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    root.addView(options)
    clockJob?.cancel()
    clockJob =
        lifecycleScope.launch {
            while (isActive && screen == "clock") {
                val now = LocalDateTime.now()
                val format = if (data.settings["clock12"] == "true") "hh:mm" else "HH:mm"
                time.text =
                    now.format(
                        DateTimeFormatter.ofPattern(
                            format + if (data.settings["clockSeconds"] == "true") ":ss" else ""
                        )
                    )
                date.text =
                    now.format(DateTimeFormatter.ofPattern("yyyy年M月d日  ")) +
                        "星期${Rules.dayNames[now.dayOfWeek.value-1]}"
                val w = Rules.week(data.table.startDate, now.toLocalDate())
                val sessions =
                    data.courses
                        .flatMap { c -> c.sessions.map { c to it.meeting } }
                        .filter {
                            it.second.day == now.dayOfWeek.value && Rules.active(it.second, w)
                        }
                        .sortedBy { it.second.startNode }
                next.text =
                    sessions
                        .firstOrNull { (_, m) ->
                            val end =
                                if (m.ownTime) m.endTime
                                else
                                    data.times.getOrNull(m.startNode + m.step - 2)?.second.orEmpty()
                            runCatching { LocalTime.parse(end) > now.toLocalTime() }
                                .getOrDefault(false)
                        }
                        ?.let { (c, m) ->
                            "${c.course.name}\n${m.room}  " +
                                (if (m.ownTime) m.startTime
                                else data.times.getOrNull(m.startNode - 1)?.first.orEmpty())
                        } ?: "今天没有更多课程了"
                delay(1000)
            }
        }
}

internal fun MainActivity.showWidgetConfig() {
    val body = page("桌面组件设置")
    body.section("添加桌面组件")
    listOf(
            "本周课程" to WeekWidget::class.java,
            "今日课程" to TodayWidget::class.java,
            "近日课程" to NextWidget::class.java,
            "今日课程（彩色列表）" to ListWidget::class.java,
        )
        .forEach { (label, cls) ->
            body.setting(label, "添加到系统桌面") {
                val manager = AppWidgetManager.getInstance(this)
                if (Build.VERSION.SDK_INT >= 26 && manager.isRequestPinAppWidgetSupported)
                    manager.requestPinAppWidget(ComponentName(this, cls), null, null)
                else message("添加桌面组件", "请长按桌面空白处，选择小部件，再找到 iTimeTable 中的「$label」。当前桌面不支持应用直接添加。")
            }
        }
    body.section("组件绑定")
    body.setting("周视图小部件样式") {
        widgetStyleKind = "week"
        navigate("widgetStyle")
    }
    body.setting("日视图小部件样式") {
        widgetStyleKind = "day"
        navigate("widgetStyle")
    }
    val ids =
        listOf(
                WeekWidget::class.java,
                TodayWidget::class.java,
                NextWidget::class.java,
                ListWidget::class.java,
            )
            .flatMap {
                AppWidgetManager.getInstance(this).getAppWidgetIds(ComponentName(this, it)).toList()
            }
    ids.forEach { id ->
        body.setting(
            "组件 $id 绑定课表",
            value =
                data.tables
                    .find { it.id == data.settings["widget.$id.table"]?.toLongOrNull() }
                    ?.name ?: data.table.name,
        ) {
            select("绑定课表", data.tables.map { it.name }) { i ->
                setOption("widget.$id.table", data.tables[i].id.toString())
            }
        }
        body.toggle("组件 $id 深色背景", data.settings["widget.$id.dark"] == "true") {
            setOption("widget.$id.dark", it.toString())
        }
    }
    body.section("预览")
    listOf("本周课程" to 0, "今日课程" to 1, "近日课程" to 2).forEach { (name, mode) ->
        body.addView(text(name, 16f).apply { setPadding(dp(16), dp(16), dp(16), dp(8)) })
        body.addView(
            ImageView(this).apply {
                setImageBitmap(Widgets.render(data, mode))
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            LinearLayout.LayoutParams(-1, dp(if (mode == 0) 300 else 180)),
        )
    }
    body.section("厂商专属组件")
    body.setting("MIUI 组件样式配置") {
        widgetStyleKind = "miui"
        navigate("widgetStyle")
    }
    body.setting("荣耀组件样式配置") {
        widgetStyleKind = "honor"
        navigate("widgetStyle")
    }
    body.setting("MIUI / 荣耀组件说明", "专属系统联动需要对应厂商系统；标准 Android 组件可在兼容桌面使用。") {
        message("厂商专属组件", "MuMu 不具备 MIUI / 荣耀专属卡片宿主。此处只验证标准 Android AppWidget，专属系统联动未实测。")
    }
}

internal fun MainActivity.showAbout() {
    val body = insetPage("关于 iTimeTable")
    val title =
        text(getString(com.wakeup.lab.R.string.app_name), 40f, 0xff758bd2.toInt(), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(36), 0, dp(8))
        }
    body.addView(title)
    body.addView(
        text("轻松安排每一周", 16f).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(32))
        }
    )
    body.section("版本")
    body.setting(getString(com.wakeup.lab.R.string.app_name), value = BuildConfig.VERSION_NAME)
    body.setting("GitHub 项目", value = "Lucky-yeyojun/iTimeTable") {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Lucky-yeyojun/iTimeTable")))
    }
    body.section("使用说明")
    body.setting("初次使用引导") { showIntro() }
    body.setting("常见问题") { navigate("help") }
    body.setting("开源许可") {
        message(
            "开源许可",
            "iTimeTable 使用 Kotlin、AndroidX、Material Components、Room、DataStore、Gson、Jsoup、JExcelAPI 等库。依赖版本、许可证与资源来源见随源码提供的依赖及资源清单。",
        )
    }
}

internal fun MainActivity.showIntro() {
    val pages =
        listOf(
            "欢迎使用 iTimeTable" to "先创建课表并设置开学日期，再添加课程或导入已有课表。",
            "导入你的课表" to "支持学校教务网页、CSV、HTML 和课表备份。导入前会显示课程预览。",
            "让课表适合你" to "在设置里调整周数、作息、背景、课程颜色和文字。",
            "随时掌握课程" to "添加桌面组件，或在设置中开启课程提醒。",
        )
    fun show(i: Int) {
        val pair = pages[i]
        com.google.android.material.dialog
            .MaterialAlertDialogBuilder(this)
            .setTitle(pair.first)
            .setMessage(pair.second)
            .setNegativeButton("跳过", null)
            .setPositiveButton(if (i == pages.lastIndex) "开始使用" else "下一步") { _, _ ->
                if (i < pages.lastIndex) show(i + 1)
            }
            .show()
    }
    show(0)
}

internal fun MainActivity.showHelp() {
    val body = page("常见问题")
    listOf(
            "为什么当前周数不正确？" to "在课表设置中设置开学日期，或点击主界面的周数选择「修改当前周」。",
            "如何导入 CSV？" to "先获取模板，填写课程名称、星期、开始节数、结束节数、老师、地点和周数。含逗号的单元格须使用双引号包围。",
            "如何设置单双周？" to "编辑课程的时间段，点击周数，可全选、选择单周、双周或任意不连续周数。",
            "如何备份和恢复？" to "点击主界面的分享按钮导出备份；在导入界面选择备份文件，确认预览后新建或覆盖课表。",
            "为什么没有课程提醒？" to "请检查通知权限、精确提醒权限和后台运行设置，并确保当前课表的作息时间有效。",
            "桌面组件不刷新怎么办？" to "确认绑定了正确课表，并检查系统是否限制后台运行。课程及设置变化会触发组件刷新。",
        )
        .forEach { (q, a) -> body.setting(q) { message(q, a) } }
}
