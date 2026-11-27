package com.wakeup.lab.ui

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.*
import androidx.room.withTransaction
import com.wakeup.lab.data.*
import com.wakeup.lab.domain.*
import com.wakeup.lab.integration.*
import com.wakeup.lab.ui.LabDialogBuilder as MaterialAlertDialogBuilder
import java.time.*

internal fun MainActivity.number(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    save: (Int) -> Unit,
) {
    editTextDialog(title, value.toString()) { s ->
        val n = s.toIntOrNull() ?: error("请输入整数")
        require(n in min..max) { "范围应为 $min–$max" }
        save(n)
    }
}

internal fun MainActivity.showTableSettings() {
    val body = insetPage("课表数据")
    val table = data.table
    val s = data.style
    body.section("")
    body.setting("课表名称", value = table.name) {
        editTextDialog("课表名称", table.name) { n ->
            require(n.isNotBlank()) { "名称不能为空" }
            vm.change { dao.update(table.copy(name = n)) }
        }
    }
    body.section("课表数据")
    body.setting("上课时间", value = "点击此处更改") { navigate("times") }
    body.dateSetting("第一周的第一天", Rules.date(table.startDate)) { date ->
        selectedWeek = 0
        vm.change { dao.update(table.copy(startDate = date.toString())) }
    }
    body.setting(
        "当前周",
        value =
            when {
                Rules.week(table.startDate) < 1 -> "学期未开始"
                Rules.week(table.startDate) > table.maxWeek -> "学期已结束"
                else -> "第 ${Rules.week(table.startDate)} 周"
            },
    ) {
        showWeekPicker()
    }
    body.setting("一天课程节数", value = "${table.nodes} 节") {
        number("一天课程节数", table.nodes, 1, 60) { n ->
            require(
                data.courses
                    .flatMap { it.sessions }
                    .all { it.meeting.startNode + it.meeting.step - 1 <= n }
            ) {
                "已有课程超出新的节数，请先修改课程"
            }
            vm.change { dao.update(table.copy(nodes = n)) }
        }
    }
    body.setting("学期周数", value = "${table.maxWeek} 周") {
        number("学期周数", table.maxWeek, 1, 60) { n ->
            require(data.courses.flatMap { it.sessions }.all { it.meeting.endWeek <= n }) {
                "已有课程超出新的学期范围，请先修改课程"
            }
            selectedWeek = selectedWeek.coerceAtMost(n)
            vm.change { dao.update(table.copy(maxWeek = n)) }
        }
    }
    body.setting("管理已添加课程") { navigate("courses") }
    body.section("课表外观")
    body.toggle("显示周六", s.showSat) { saveStyle { showSat = it } }
    body.toggle("显示周日", s.showSun) { saveStyle { showSun = it } }
    body.toggle("显示非本周课程", s.showOtherWeekCourse) { saveStyle { showOtherWeekCourse = it } }
    body.setting("课程格子高度", value = "${s.itemHeight} dp") {
        number("课程格子高度", s.itemHeight, 24, 200) { n -> saveStyle { itemHeight = n } }
    }
    body.setting("格子圆角半径", value = "${s.radius} dp") {
        number("格子圆角半径", s.radius, 0, 32) { n -> saveStyle { radius = n } }
    }
    body.setting("更多外观设置", "背景、文字颜色和大小、格子高度和不透明度……") { navigate("appearance") }
    body.section("")
    body.setting("将此课表配置用作默认配置", "新建课表将使用此外观、学期周数和节数；上课时间、课表名称和开学日期单独设置。") {
        vm.change { setting("defaultTable", gson.toJson(table)) }
        toast("已保存为默认配置")
    }
}

internal fun MainActivity.showTimes() {
    val body =
        page("上课时间", "管理") {
            select("时间表管理", listOf("新建时间表", "重命名当前时间表", "复制当前时间表", "删除当前时间表")) { i ->
                val t =
                    data.timeTables.find { it.id == data.table.timeTableId }
                        ?: data.timeTables.first()
                when (i) {
                    0 ->
                        editTextDialog("时间表名称", "新时间表") { n ->
                            require(n.isNotBlank())
                            vm.change {
                                val id =
                                    dao.insert(
                                        TimeTable(
                                            name = n,
                                            timesJson = encodeTimes(Rules.defaultTimes),
                                        )
                                    )
                                dao.update(data.table.copy(timeTableId = id))
                            }
                        }
                    1 ->
                        editTextDialog("时间表名称", t.name) { n ->
                            require(n.isNotBlank())
                            vm.change { dao.update(t.copy(name = n)) }
                        }
                    2 ->
                        vm.change {
                            val id = dao.insert(t.copy(id = 0, name = t.name + "（副本）"))
                            dao.update(data.table.copy(timeTableId = id))
                        }
                    3 ->
                        if (data.timeTables.size == 1) toast("至少保留一个时间表")
                        else
                            MaterialAlertDialogBuilder(this)
                                .setTitle("删除时间表？")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("删除") { _, _ ->
                                    vm.change {
                                        val replacement = data.timeTables.first { it.id != t.id }
                                        data.tables
                                            .filter { it.timeTableId == t.id }
                                            .forEach {
                                                dao.update(it.copy(timeTableId = replacement.id))
                                            }
                                        dao.deleteTimeTable(t.id)
                                    }
                                }
                                .show()
                }
            }
        }
    val table = data.timeTables.find { it.id == data.table.timeTableId } ?: data.timeTables.first()
    body.section("当前时间表")
    body.setting(table.name, "此课表绑定的时间表") {
        select("选择时间表", data.timeTables.map { it.name }, data.timeTables.indexOf(table)) { i ->
            vm.change { dao.update(data.table.copy(timeTableId = data.timeTables[i].id)) }
        }
    }
    body.section("课程时长与课间")
    fun saveTimeConfig(config: TimeTable) {
        val times =
            TimeOperations.normalize(
                data.times,
                config.sameLen,
                config.courseLen,
                config.sameBreakLen,
                config.breakLen,
            )
        vm.change { dao.update(config.copy(timesJson = encodeTimes(times))) }
    }
    body.toggle("统一课程时长", table.sameLen) {
        runCatching { saveTimeConfig(table.copy(sameLen = it)) }.onFailure { error(it) }
    }
    body.setting("课程时长", value = "${table.courseLen} 分钟") {
        number("课程时长", table.courseLen, 1, 240) { n -> saveTimeConfig(table.copy(courseLen = n)) }
    }
    body.toggle("统一课间时长", table.sameBreakLen) {
        runCatching { saveTimeConfig(table.copy(sameBreakLen = it)) }.onFailure { error(it) }
    }
    body.setting("课间时长", value = "${table.breakLen} 分钟") {
        number("课间时长", table.breakLen, 0, 180) { n -> saveTimeConfig(table.copy(breakLen = n)) }
    }
    body.setting("批量生成时间", "从第 1 节开始，按课程时长和课间连续生成") {
        pickTime(data.times.firstOrNull()?.first?.ifBlank { "08:00" } ?: "08:00") { start ->
            val result =
                TimeOperations.generate(start, data.table.nodes, table.courseLen, table.breakLen)
            vm.change { dao.update(table.copy(timesJson = encodeTimes(result))) }
        }
    }
    body.section("节次时间")
    for (n in 1..data.table.nodes) {
        val t = data.times.getOrNull(n - 1) ?: ("" to "")
        body.setting("第 $n 节", value = "${t.first.ifBlank{"未设置"}} - ${t.second.ifBlank{"未设置"}}") {
            pickTime(t.first) { start ->
                pickTime(
                    t.second.ifBlank {
                        LocalTime.parse(start).plusMinutes(table.courseLen.toLong()).toString()
                    }
                ) { end ->
                    if (LocalTime.parse(start) >= LocalTime.parse(end)) {
                        toast("下课时间必须晚于上课时间")
                        return@pickTime
                    }
                    val times = data.times.toMutableList()
                    while (times.size < n) times.add("" to "")
                    times[n - 1] = start to end
                    val normalized =
                        TimeOperations.normalize(
                            times,
                            table.sameLen,
                            table.courseLen,
                            table.sameBreakLen,
                            table.breakLen,
                            n - 1,
                        )
                    vm.change { dao.update(table.copy(timesJson = encodeTimes(normalized))) }
                }
            }
        }
    }
}

internal fun MainActivity.showReminderSettings() {
    val body = insetPage("课程提醒")
    val prefs = data.settings
    body.section("课程提醒")
    body.toggle("开启上课提醒", prefs["reminder"] == "true") { enabled ->
        setOption("reminder", enabled.toString())
        if (enabled && Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
    }
    body.toggle("提醒通知常驻", prefs["reminderOngoing"] == "true") {
        setOption("reminderOngoing", it.toString())
    }
    body.setting(
        "提醒时触发的操作",
        "将手机静音或振动后，需要手动恢复铃声",
        value =
            listOf("仅通知", "通知并静音", "通知并振动")[
                (prefs["silenceMode"]?.toIntOrNull() ?: 0).coerceIn(0, 2)],
    ) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 24 && !manager.isNotificationPolicyAccessGranted) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            toast("请授予免打扰权限后重新选择")
        } else
            select("提醒时触发的操作", listOf("仅通知", "通知并静音", "通知并振动")) {
                setOption("silenceMode", it.toString())
            }
    }
    body.setting("提醒通知样式", "铃声、振动和通知显示方式") {
        if (Build.VERSION.SDK_INT >= 26)
            startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, "courses")
            )
        else
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName"),
                )
            )
    }
    body.setting("提前几分钟提醒", value = (prefs["reminderMinutes"] ?: "20") + " 分钟") {
        number("提前几分钟提醒", prefs["reminderMinutes"]?.toIntOrNull() ?: 20, 0, 120) {
            setOption("reminderMinutes", it.toString())
        }
    }
    body.toggle("开启下课提醒", prefs["endReminder"] == "true") {
        setOption("endReminder", it.toString())
    }
    body.setting("下课前几分钟提醒", value = (prefs["endMinutes"] ?: "0") + " 分钟") {
        number("下课前几分钟提醒", prefs["endMinutes"]?.toIntOrNull() ?: 0, 0, 60) {
            setOption("endMinutes", it.toString())
        }
    }
    body.setting(
        "精确提醒权限",
        value =
            if (
                Build.VERSION.SDK_INT < 31 ||
                    (getSystemService(Context.ALARM_SERVICE) as AlarmManager)
                        .canScheduleExactAlarms()
            )
                "已允许"
            else "未允许",
    ) {
        if (Build.VERSION.SDK_INT >= 31)
            runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName"),
                        )
                    )
                }
                .onFailure { error(it) }
    }
    body.section("后台运行权限")
    body.setting("允许后台运行和自启", "打开应用系统设置") {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }
    body.setting(
        "忽略电池优化",
        value =
            if (
                (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .isIgnoringBatteryOptimizations(packageName)
            )
                "已忽略"
            else "未忽略",
    ) {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

internal fun MainActivity.showAdvanced() {
    val body = page("高级功能")
    body.section("课程工具")
    body.setting("调课工具") { navigate("shift") }
    body.setting("桌面组件样式") { navigate("widget") }
    body.setting("时钟模式") { navigate("clock") }
    body.section("个性化")
    if (Build.VERSION.SDK_INT >= 31)
        body.toggle(
            "根据壁纸应用动态配色",
            getSharedPreferences("appearance", 0).getBoolean("dynamicColors", false),
        ) { enabled ->
            getSharedPreferences("appearance", 0)
                .edit()
                .putBoolean("dynamicColors", enabled)
                .apply()
            recreate()
        }
    body.setting("自定义空视图图片") {
        select("空视图图片", listOf("选择图片", "恢复默认")) { choice ->
            if (choice == 0) chooseEmptyImage.launch(arrayOf("image/*"))
            else setOption("emptyImage", "")
        }
    }
    body.setting("自定义课表背景") { chooseBackground.launch(arrayOf("image/*")) }
    body.setting("课表样式") { navigate("tableSettings") }
    body.section("课程提醒")
    body.setting("课程提醒和后台权限", "上课提醒、下课提醒、常驻通知、静音和振动") { navigate("reminderSettings") }
}

internal fun MainActivity.showShift() {
    val body = page("调课工具")
    body.section("批量移动节次")
    body.setting("移动课程节次", "将指定节次之后的课程整体向前或向后移动") {
        number("将第几节之后的课程移动", 0, 0, data.table.nodes) { after ->
            select("移动方向", listOf("往前", "往后")) { direction ->
                number("移动几节", 1, 1, data.table.nodes) { count ->
                    val delta = if (direction == 0) -count else count
                    val changes =
                        data.courses.map {
                            it.course.id to
                                CourseOperations.shiftPeriods(
                                    it.draft(),
                                    after,
                                    delta,
                                    data.table.nodes,
                                    data.table.maxWeek,
                                )
                        }
                    confirmCourseChanges("移动课程节次", changes)
                }
            }
        }
    }
    body.section("按日期调课")
    body.setting("将某天的课程移动至另一天", "只调整所选日期的课程，保留其他周的安排") {
        pickDate(LocalDate.now()) { from ->
            pickDate(from.plusDays(1)) { to ->
                val changes =
                    data.courses.map {
                        it.course.id to
                            CourseOperations.moveDate(
                                it.draft(),
                                data.table.startDate,
                                data.table.maxWeek,
                                from,
                                to,
                            )
                    }
                confirmCourseChanges("将 $from 的课移动至 $to", changes)
            }
        }
    }
    body.section("按课程修改")
    data.courses.forEach { c ->
        body.setting(c.course.name) {
            editingId = c.course.id
            draft = c.draft()
            navigate("editor")
        }
    }
}

private fun MainActivity.pickDate(initial: LocalDate, chosen: (LocalDate) -> Unit) {
    DatePickerDialog(
            this,
            { _, y, m, d ->
                runCatching { chosen(LocalDate.of(y, m + 1, d)) }.onFailure { error(it) }
            },
            initial.year,
            initial.monthValue - 1,
            initial.dayOfMonth,
        )
        .show()
}

private fun MainActivity.confirmCourseChanges(
    title: String,
    changes: List<Pair<Long, CourseDraft>>,
) {
    val changed =
        changes.filter { (id, draft) -> data.courses.first { it.course.id == id }.draft() != draft }
    changed.forEach { Rules.validate(it.second, data.table.nodes, data.table.maxWeek) }
    if (changed.isEmpty()) {
        toast("没有需要调整的课程")
        return
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage("将修改 ${changed.size} 门课程，请确认。")
        .setNegativeButton("取消", null)
        .setPositiveButton("确定") { _, _ ->
            vm.change {
                db.withTransaction {
                    changed.forEach { saveCourse(data.table, it.second, it.first) }
                }
            }
        }
        .show()
}
