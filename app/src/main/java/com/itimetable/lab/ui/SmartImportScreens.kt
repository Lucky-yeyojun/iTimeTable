package com.itimetable.lab.ui

import android.graphics.BitmapFactory
import android.view.*
import android.widget.*
import androidx.lifecycle.lifecycleScope
import com.google.gson.*
import com.itimetable.lab.R
import com.itimetable.lab.data.*
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.*
import java.time.LocalDate
import kotlinx.coroutines.*

internal fun MainActivity.startSmartImport(text: String = "", label: String = "") {
    val state = vm.intelligence
    state.imported = null
    state.showReview = false
    state.status = ""
    if (text.isNotBlank()) {
        state.source(text, label)
        state.imageFile?.let { java.io.File(it).delete() }
        state.imageFile = null
    }
    navigate("smartImport")
}

internal fun cleanSmartText(value: String): String = SmartSourceText.clean(value)

internal fun MainActivity.showSmartImport() {
    val state = vm.intelligence
    val body = page("智能导入", "设置") { navigate("aiSettings") }
    aiHero(
        body,
        "一张课表，就够了",
        "截图、网页或文字，都能整理成课表。\n已有信息先保存，缺少的内容稍后补齐。",
        R.drawable.ic_lucide_scan_text,
    )
    val source = aiCard(body)
    val shortcuts = row()
    shortcuts.addView(
        aiAction("选择截图") {
                chooseSmartImage.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
                            .ImageOnly
                    )
                )
            }
            .apply { isEnabled = !state.busy },
        LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(8) },
    )
    shortcuts.addView(
        aiAction("选择表格") { chooseSmartFile.launch(arrayOf("*/*")) }
            .apply { isEnabled = !state.busy },
        LinearLayout.LayoutParams(0, dp(44), 1f),
    )
    source.addView(shortcuts)
    aiCaption(source, "教务网页：选择学校并登录，在浏览器菜单中选择「智能识别」。")
    if (state.imageFile != null) {
        source.addView(
            ImageView(this).apply {
                setImageBitmap(BitmapFactory.decodeFile(state.imageFile))
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "待识别的课表截图"
                isEnabled = !state.busy
                setOnClickListener {
                    chooseSmartImage.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts
                                .PickVisualMedia
                                .ImageOnly
                        )
                    )
                }
            },
            LinearLayout.LayoutParams(-1, dp(190)),
        )
        source.addView(
            text("移除截图", 12f, AI_MUTED).apply {
                gravity = Gravity.END
                isEnabled = !state.busy
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener {
                    state.imageFile?.let { java.io.File(it).delete() }
                    state.imageFile = null
                    state.changed()
                }
            }
        )
    }
    val sourceField =
        aiField(
            source,
            if (state.sourceName.isBlank()) "课表文字（也可作为截图补充）" else state.sourceName,
            state.sourceText,
            true,
        ) {
            state.sourceText = it
            if (it != state.sourceOriginalDisplay) state.sourceGeometry = null
        }
    sourceField.isEnabled = !state.busy
    aiCaption(source, "所选课表内容将发送至 DeepSeek。请确认已移除姓名、学号等无关信息；登录密码和 Cookie 不会随网页识别发送。")
    source.addView(
        aiAction(if (state.busy) "正在识别…" else "开始识别课表") {
                state.sourceText = cleanSmartText(state.sourceText)
                val text =
                    state.sourceGeometry.takeIf { state.sourceText == state.sourceOriginalDisplay }
                        ?: state.sourceText
                val imageFile = state.imageFile
                if (text.isBlank() && imageFile == null) {
                    notice("请先粘贴课表文字或选择截图")
                    return@aiAction
                }
                if (text.length > SmartImport.MAX_TEXT) {
                    notice("内容较多，请分批识别")
                    return@aiAction
                }
                runIntelligence { client ->
                    val image =
                        withContext(Dispatchers.IO) {
                            imageFile?.let {
                                "data:image/jpeg;base64," +
                                    android.util.Base64.encodeToString(
                                        java.io.File(it).readBytes(),
                                        android.util.Base64.NO_WRAP,
                                    )
                            }
                        }
                    state.review(client.import(text, image))
                }
            }
            .apply { isEnabled = !state.busy },
        LinearLayout.LayoutParams(-1, dp(46)),
    )
    aiProgress(source)
    val extra = aiCard(body, 16)
    extra.addView(text("先看看效果", 14f, ink(0xff263043.toInt()), true))
    extra.addView(
        text("用示例体验课程校对与缺失信息提示，无需联网。", 12f, AI_MUTED).apply { setPadding(0, dp(5), 0, dp(14)) }
    )
    extra.addView(
        text("打开示例课表  ›", 14f, AI_BLUE, true).apply {
            setPadding(0, dp(4), 0, dp(4))
            contentDescription = "打开智能导入示例"
            isEnabled = !state.busy
            setOnClickListener {
                state.review(SmartImport.example())
                state.changed()
            }
        }
    )
    if (state.sourceText.isNotBlank() || state.imageFile != null || state.imported != null) {
        body.addView(
            text("清除本次草稿", 12f, AI_MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    LabDialogBuilder(this@showSmartImport)
                        .setTitle("清除本次草稿？")
                        .setMessage("只移除未导入的文字和截图，已保存的课表会保留。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清除") { _, _ ->
                            state.job?.cancel()
                            state.discardDraft(applicationContext)
                            state.changed()
                        }
                        .show()
                }
            }
        )
    }
}

internal fun MainActivity.openSmartReview(source: SmartSchedule) {
    vm.intelligence.review(source)
    vm.intelligence.showReview = false
    navigate("smartReview")
}

internal fun MainActivity.showSmartReview() {
    val state = vm.intelligence
    val source =
        state.imported
            ?: run {
                showSmartImport()
                return
            }
    val body = page("校对课表")
    val reviews = source.courses.mapIndexed { i, c -> SmartImport.review(c, i) }
    val pending = reviews.count { it.pending.isNotEmpty() }
    val heading = aiCard(body, 20)
    heading.addView(text("准备好你的新学期", 23f, ink(0xff263043.toInt()), true))
    heading.addView(
        text(
                "" +
                    reviews.size +
                    " 门课程  ·  " +
                    (reviews.size - pending) +
                    " 门可排入  ·  " +
                    pending +
                    " 门待完善",
                12f,
                AI_MUTED,
            )
            .apply { setPadding(0, dp(9), 0, dp(16)) }
    )
    val dateRow = row()
    dateRow.addView(
        text("首周周一", 14f, ink(0xff263043.toInt()), true),
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    val dateValue = state.monday ?: SmartImport.monday(source) ?: Rules.monday(LocalDate.now())
    dateRow.addView(
        text(if (state.mondayConfirmed) dateValue.toString() + "  ⌄" else "点此设置  ⌄", 13f, AI_BLUE)
            .apply {
                contentDescription = "设置首周周一日期"
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background =
                    rounded(
                        if (darkTheme()) 0xff343d5e.toInt() else 0xffedf0ff.toInt(),
                        dp(15).toFloat(),
                    )
                setOnClickListener {
                    showDatePopover(this, dateValue) { selected ->
                        state.monday = Rules.monday(selected)
                        state.mondayConfirmed = true
                        if (selected.dayOfWeek.value != 1) notice("已选择当周周一：" + state.monday)
                        state.changed()
                    }
                }
            }
    )
    heading.addView(dateRow)
    if (!state.mondayConfirmed) aiCaption(heading, "请设置首周周一，周次和实际日期才能对应。现在也可以先导入，之后继续完善。", true)
    if (
        SmartImport.times(source, SmartImport.nodes(source)).any {
            it.first.isBlank() || it.second.isBlank()
        }
    )
        aiCaption(heading, "未提供具体上课钟点：节次照常保留，上课时间留空。导入后可在「上课时间」统一设置。", true)
    val overlaps = SmartImport.conflicts(source)
    if (overlaps > 0) aiCaption(heading, "发现 " + overlaps + " 处时间重叠，课程都会保留，请留意校对。", true)
    val table =
        Table(
            name = source.name.orEmpty(),
            startDate = dateValue.toString(),
            maxWeek = SmartImport.maxWeek(source),
            nodes = SmartImport.nodes(source),
        )
    val previewData =
        data.copy(
            table = table,
            style = source.style ?: Style(),
            agendaEvents = emptyList(),
            agendaCompletions = emptyList(),
            settings = data.settings + ("mergeAgendaCourses" to "false"),
            times = SmartImport.times(source, table.nodes),
            importBatches =
                listOf(ImportBatch("preview", table.id, 0, state.mondayConfirmed, "", 0)),
            courses =
                reviews.mapIndexed { i, review ->
                    FullCourse(
                        Course(
                            id = i.toLong() + 1,
                            tableId = 0,
                            name = review.draft.name,
                            color = review.draft.color,
                        ),
                        review.draft.meetings.map {
                            CourseMeeting(courseId = i.toLong() + 1, meeting = it)
                        },
                    )
                },
        )
    val preview = aiCard(body, 12)
    preview.addView(
        text("第 1 周 · 排课预览", 12f, AI_MUTED).apply { setPadding(dp(5), dp(2), 0, dp(8)) }
    )
    preview.addView(
        ImageView(this).apply {
            setImageBitmap(WeekWidgetRenderer(previewData, 1, darkTheme(), 340, 220).preview())
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_START
            contentDescription = "智能导入周课表预览"
        },
        LinearLayout.LayoutParams(-1, -2),
    )
    aiCaption(preview, "缺少排课信息的课程显示在下面，已有内容不会丢失。")
    preview.addView(
        text("查看完整课表  ›", 13f, AI_BLUE, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener {
                val (sheet, content) = iosSheet("完整课表预览")
                val image =
                    ImageView(this@showSmartReview).apply {
                        setImageBitmap(
                            WeekWidgetRenderer(previewData, 1, darkTheme(), 320)
                                .preview(table.nodes)
                        )
                        adjustViewBounds = true
                        scaleType = ImageView.ScaleType.FIT_START
                    }
                content.addView(
                    InsetScrollView(this@showSmartReview).apply {
                        addView(image, android.view.ViewGroup.LayoutParams(-1, -2))
                    },
                    LinearLayout.LayoutParams(
                        -1,
                        (resources.displayMetrics.heightPixels * .58f).toInt(),
                    ),
                )
                sheet.present()
            }
        }
    )
    val title = aiCard(body, 14)
    aiField(title, "课表名称", source.name.orEmpty()) { source.name = it }
    reviews.forEachIndexed { i, review ->
        smartCourseCard(body, review, i) {
            editSmartCourse(review.source) { edited ->
                state.imported =
                    source.copy(courses = source.courses.toMutableList().apply { set(i, edited) })
                state.changed()
            }
        }
    }
    body.addView(
        aiAction("导入全部 " + reviews.size + " 门课程") {
                if (state.busy) return@aiAction
                val token = state.token
                val monday = state.monday.takeIf { state.mondayConfirmed }
                val current = data.table.id
                state.busy = true
                state.changed()
                lifecycleScope.launch {
                    try {
                        val id =
                            withContext(Dispatchers.IO) {
                                vm.repository.importSmart(source, monday, current, token).also {
                                    vm.repository.setting("currentTable", it.toString())
                                    SystemRefresh.update(this@showSmartReview)
                                }
                            }
                        state.discardDraft(applicationContext)
                        selectedWeek = 1
                        history.clear()
                        screen = "schedule"
                        vm.reload()
                        notice(
                            "已导入 " +
                                reviews.size +
                                " 门课程" +
                                if (monday == null) "，请设置首周周一日期" else ""
                        )
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error(failure)
                    } finally {
                        state.busy = false
                        state.changed()
                    }
                }
            }
            .apply { isEnabled = !state.busy },
        LinearLayout.LayoutParams(-1, dp(48)),
    )
    aiCaption(body, "保存为新课表，原课表保留。缺失信息可稍后补充。")
}

internal fun MainActivity.smartCourseCard(
    body: LinearLayout,
    review: SmartReview,
    index: Int,
    action: () -> Unit,
) {
    val card = aiCard(body, 16)
    val line = row()
    line.addView(
        View(this).apply {
            background =
                rounded(android.graphics.Color.parseColor(review.draft.color), dp(2).toFloat())
        },
        LinearLayout.LayoutParams(dp(4), dp(30)).apply { rightMargin = dp(12) },
    )
    val labels = column()
    labels.addView(text(review.draft.name, 16f, ink(0xff263043.toInt()), true))
    labels.addView(
        text(
                (listOfNotNull(review.source.room, review.source.teacher) +
                        review.source.meetings.flatMap { listOfNotNull(it.room, it.teacher) })
                    .distinct()
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { "教师、教室可稍后补充" },
                11.5f,
                AI_MUTED,
            )
            .apply { setPadding(0, dp(4), 0, 0) }
    )
    line.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
    line.addView(text("校对 ›", 12f, AI_BLUE))
    card.addView(line)
    val details =
        review.source.meetings.joinToString("\n") {
            (it.day?.takeIf { d -> d in 1..7 }?.let { d -> "周" + Rules.dayNames[d - 1] }
                ?: "星期待定") +
                "  ·  " +
                (if (it.startNode != null && it.endNode != null)
                    "第 " + it.startNode + "–" + it.endNode + " 节"
                else "节次待定") +
                "  ·  " +
                (it.weeks?.takeIf { w -> w.isNotBlank() }?.let { w -> w + " 周" } ?: "周次待定")
        }
    card.addView(
        text(details.ifBlank { "排课信息待完善" }, 12f, ink(0xff737e91.toInt())).apply {
            setPadding(dp(16), dp(11), 0, 0)
            setLineSpacing(dp(4).toFloat(), 1f)
        }
    )
    if (review.pending.isNotEmpty())
        card.addView(
            text("已保留 · " + review.pending.joinToString("；"), 11f, ink(0xffab783a.toInt())).apply {
                setPadding(dp(16), dp(8), 0, 0)
            }
        )
    if (review.missing.isNotEmpty())
        card.addView(
            text("未提供：" + review.missing.joinToString("、"), 11f, AI_MUTED).apply {
                setPadding(dp(16), dp(6), 0, 0)
            }
        )
    card.contentDescription = "校对课程 " + (index + 1) + " " + review.draft.name
    card.setOnClickListener { if (!vm.intelligence.busy) action() }
}

internal fun MainActivity.showSmartReminder() {
    if (data.importBatches.isEmpty()) return
    val pending =
        data.importNotes.count { note ->
            runCatching {
                    SmartImport.review(Gson().fromJson(note.payload, SmartCourse::class.java))
                        .pending
                        .isNotEmpty()
                }
                .getOrDefault(true)
        }
    val dateUnknown = data.importBatches.any { !it.mondayConfirmed }
    val clockUnknown =
        data.courses
            .flatMap { it.sessions }
            .any { s ->
                val m = s.meeting
                !m.ownTime &&
                    (data.times.getOrNull(m.startNode - 1)?.first.isNullOrBlank() ||
                        data.times.getOrNull(m.startNode + m.step - 2)?.second.isNullOrBlank())
            }
    if (!dateUnknown && pending == 0 && !clockUnknown) return
    val panel =
        GlassPanel(this, glassScene, 18).apply {
            tag = "smart_import_reminder"
            adaptsToBackdrop = false
        }
    val label =
        when {
            dateUnknown -> "请设置首周周一日期"
            pending > 0 -> "" + pending + " 门课程待完善排课信息"
            else -> "请按学校作息设置上课时间"
        }
    panel.addView(
        text(label + "  ›", 12f, AI_BLUE, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "完善智能导入课表"
            setOnClickListener { navigate("smartStatus") }
        },
        FrameLayout.LayoutParams(-1, -1),
    )
    glassScene.chrome.addView(
        panel,
        FrameLayout.LayoutParams(-1, dp(34), Gravity.BOTTOM).apply {
            setMargins(dp(36), 0, dp(36), dp(if (glassEnabled()) 85 else 14))
        },
    )
}

internal fun MainActivity.editSmartCourse(original: SmartCourse, save: (SmartCourse) -> Unit) {
    val edited = Gson().fromJson(Gson().toJson(original), SmartCourse::class.java)
    if (edited.meetings.isEmpty()) edited.meetings = listOf(SmartMeeting())
    val (sheet, body) = iosSheet("校对课程")
    val baseline = Gson().toJson(edited)
    (sheet as GuardedBottomSheetDialog).apply {
        trackInputChanges = false
        hasUnsavedChanges = { Gson().toJson(edited) != baseline }
    }
    val form = column()
    val scroll =
        InsetScrollView(this).apply {
            addView(form)
            isVerticalScrollBarEnabled = false
        }
    body.addView(
        scroll,
        LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * .48f).toInt()),
    )
    lateinit var bind: () -> Unit
    bind = {
        form.removeAllViews()
        aiField(form, "课程名称", edited.name.orEmpty()) { edited.name = it.takeIf(String::isNotBlank) }
        aiField(form, "教师", edited.teacher.orEmpty()) {
            edited.teacher = it.takeIf(String::isNotBlank)
        }
        aiField(form, "教室", edited.room.orEmpty()) { edited.room = it.takeIf(String::isNotBlank) }
        edited.meetings.forEachIndexed { i, m ->
            form.section("第 " + (i + 1) + " 个时间段")
            form.setting(
                "星期",
                value = m.day?.takeIf { it in 1..7 }?.let { "周" + Rules.dayNames[it - 1] } ?: "待完善",
            ) {
                select("选择星期", listOf("待完善") + Rules.dayNames.map { "周" + it }) {
                    m.day = it.takeIf { d -> d > 0 }
                    bind()
                }
            }
            aiField(form, "开始节次 " + (i + 1), m.startNode?.toString().orEmpty()) {
                    m.startNode = it.toIntOrNull()
                }
                .inputType = android.text.InputType.TYPE_CLASS_NUMBER
            aiField(form, "结束节次 " + (i + 1), m.endNode?.toString().orEmpty()) {
                    m.endNode = it.toIntOrNull()
                }
                .inputType = android.text.InputType.TYPE_CLASS_NUMBER
            aiField(form, "周次 " + (i + 1), m.weeks.orEmpty()) {
                m.weeks = it.takeIf(String::isNotBlank)
            }
            aiCaption(form, "例如：1-16、2-17单、1,3,5。没有周次可留空。")
            aiField(form, "本时段教室 " + (i + 1), m.room.orEmpty()) {
                m.room = it.takeIf(String::isNotBlank)
            }
            aiField(form, "本时段教师 " + (i + 1), m.teacher.orEmpty()) {
                m.teacher = it.takeIf(String::isNotBlank)
            }
            aiField(form, "上课时间 " + (i + 1), m.startTime.orEmpty()) {
                m.startTime = it.takeIf(String::isNotBlank)
            }
            aiField(form, "下课时间 " + (i + 1), m.endTime.orEmpty()) {
                m.endTime = it.takeIf(String::isNotBlank)
            }
        }
        form.addView(
            text("＋ 添加时间段", 14f, AI_BLUE).apply {
                setPadding(0, dp(16), 0, dp(12))
                setOnClickListener {
                    edited.meetings = edited.meetings + SmartMeeting()
                    bind()
                }
            }
        )
        aiField(form, "备注", edited.note.orEmpty(), true) { edited.note = it }
        if (!edited.evidence.isNullOrBlank()) {
            form.section("来源片段")
            aiCaption(form, edited.evidence!!)
        }
    }
    bind()
    body.addView(
        aiAction("保留这些信息") {
            save(edited)
            sheet.dismiss()
        },
        LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10) },
    )
    sheet.present()
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(sheet.window!!.decorView) {
        _,
        insets ->
        val keyboard = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
        val safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val height =
            minOf(
                    (resources.displayMetrics.heightPixels * .48f).toInt(),
                    ((resources.displayMetrics.heightPixels - keyboard - safe.top - safe.bottom) *
                            .9f)
                        .toInt() - dp(130),
                )
                .coerceAtLeast(dp(100))
        if (scroll.layoutParams.height != height)
            scroll.layoutParams = scroll.layoutParams.apply { this.height = height }
        insets
    }
}

internal fun MainActivity.showSmartStatus() {
    val body = page("完善课表")
    val unconfirmed = data.importBatches.any { !it.mondayConfirmed }
    aiHero(body, "让时间准确对应", "已保存的课程都在这里。\n补齐日期与时间，就能更好地使用提醒和助手。")
    val group = aiCard(body, 14)
    group.dateSetting("首周周一", Rules.date(data.table.startDate)) { date ->
        val monday = Rules.monday(date)
        vm.change { confirmSmartMonday(data.table.id, monday) }
        if (date != monday) notice("已选择当周周一：" + monday)
    }
    if (unconfirmed) aiCaption(group, "首周周一尚未确认，请点选正确日期。", true)
    group.setting(
        "上课时间",
        if (data.times.all { it.first.isBlank() }) "具体钟点尚未提供，按学校作息设置即可" else "管理各节课的起止时间",
    ) {
        navigate("times")
    }
    body.section("课程信息")
    data.courses.forEachIndexed { i, full ->
        val note = data.importNotes.find { it.courseId == full.course.id }
        val source =
            note?.let {
                runCatching { Gson().fromJson(it.payload, SmartCourse::class.java) }.getOrNull()
            }
        if (source != null)
            smartCourseCard(body, SmartImport.review(source, i), i) {
                editSmartCourse(source) { edited ->
                    vm.change { saveSmartCourse(data.table, full.course.id, edited) }
                }
            }
        else body.setting(full.course.name, "已完善 · 点击查看") { showCourse(full) }
    }
    data.importBatches.lastOrNull()?.let { batch ->
        body.section("导入管理")
        body.setting("撤销这次导入", "仅在导入后尚未编辑课表时可用") {
            LabDialogBuilder(this)
                .setTitle("撤销导入？")
                .setMessage("将移除这次新建的课表，原课表会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("撤销") { _, _ ->
                    vm.change {
                        val id = undoSmart(batch.id)
                        setting("currentTable", id.toString())
                    }
                    selectedWeek = 0
                    screen = "schedule"
                }
                .show()
        }
    }
}
