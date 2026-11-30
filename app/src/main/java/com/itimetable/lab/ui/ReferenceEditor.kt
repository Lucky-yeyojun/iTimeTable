package com.itimetable.lab.ui

import android.graphics.Color
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.R
import com.itimetable.lab.domain.*
import kotlinx.coroutines.launch

internal fun MainActivity.showReferenceEditor() {
    showSchedule()
    if (editorSheet?.isShowing == true) return
    val sheet = GuardedBottomSheetDialog(this)
    editorSheet = sheet
    val originalDraft=courseDraftBaseline ?: vm.repository.gson.toJson(draft).also {courseDraftBaseline=it}
    sheet.hasUnsavedChanges={vm.repository.gson.toJson(draft)!=originalDraft}
    val body =
        column().apply {
            setPadding(dp(14), dp(10), dp(14), dp(16))
            setBackgroundColor(pageColor())
            isFocusableInTouchMode = true
        }
    val header = FrameLayout(this)
    header.addView(
        text(if (editingId == 0L) "添加课程" else "修改课程", 18f, 0xff202128.toInt(), true).apply {
            gravity = Gravity.CENTER
        },
        FrameLayout.LayoutParams(-1, -1),
    )
    header.addView(
        sheetCloseControl("关闭课程表单",surface=false) {sheet.requestUserDismiss()},
        FrameLayout.LayoutParams(dp(44),dp(44),Gravity.START or Gravity.CENTER_VERTICAL),
    )
    val save =
        text("保存", 14f, IOS_ACCENT, true).apply {
            gravity = Gravity.CENTER
            background =
                rounded(if (darkTheme()) 0xff30323c.toInt() else Color.WHITE, dp(15).toFloat())
        }
    header.addView(
        save,
        FrameLayout.LayoutParams(dp(64), dp(40), Gravity.END or Gravity.CENTER_VERTICAL),
    )
    body.addView(header, LinearLayout.LayoutParams(-1, dp(54)))
    val maxBody =
        (resources.displayMetrics.heightPixels -
                systemBarInsets.top -
                systemBarInsets.bottom -
                dp(100))
            .coerceAtLeast(dp(220))
    val scroll =
        object : InsetScrollView(this) {
                override fun onMeasure(w: Int, h: Int) {
                    val cap =
                        if (View.MeasureSpec.getMode(h) == View.MeasureSpec.UNSPECIFIED) maxBody
                        else minOf(maxBody, View.MeasureSpec.getSize(h))
                    super.onMeasure(
                        w,
                        View.MeasureSpec.makeMeasureSpec(
                            cap.coerceAtLeast(dp(100)),
                            View.MeasureSpec.EXACTLY,
                        ),
                    )
                }
            }
            .apply { isVerticalScrollBarEnabled = false }
    val form = column().apply { setPadding(0, dp(10), 0, dp(20)) }
    scroll.addView(form)
    body.addView(scroll, LinearLayout.LayoutParams(-1, -2))
    var saving = false
    fun updateSave() {
        save.isEnabled = !saving && draft.name.isNotBlank() && draft.meetings.isNotEmpty()
        save.setTextColor(if (save.isEnabled) IOS_ACCENT else 0xffb3b5bd.toInt())
    }
    fun bindForm() {
        form.removeAllViews()
        val nameRow = form.setting("").apply { removeAllViews(); setPadding(dp(14), 0, dp(14), 0) }
        nameRow.addView(
            EditText(this).apply {
                id = R.id.et_name
                contentDescription = "课程名称"
                hint = "输入课程名称"
                textSize = 16f
                setTextColor(ink(0xff202128.toInt()))
                setHintTextColor(0xffb3b5bd.toInt())
                setSingleLine()
                background = null
                setPadding(0, dp(6), 0, dp(6))
                setText(draft.name)
                doAfterTextChanged {
                    draft.name = it.toString()
                    updateSave()
                }
            },
            LinearLayout.LayoutParams(-1, dp(48)),
        )
        fun field(title: String, icon: Int, value: String, action: (TextView) -> Unit): TextView {
            lateinit var label: TextView
            val entry = form.insetEntry(title, icon, value.ifBlank { "选填" }) { action(label) }
            label = entry.getChildAt(2) as TextView
            return label
        }
        val color = runCatching { Color.parseColor(draft.color) }.getOrDefault(IOS_ACCENT)
        form.colorSetting("颜色", color) { value ->
            draft.color = "#%06X".format(value and 0xffffff)
            form.findViewWithTag<ColorWell>("editor_color_well")?.let {
                it.color = value
                it.invalidate()
            }
        }
        val colorRow = form.getChildAt(form.childCount - 1) as LinearLayout
        (colorRow.getChildAt(colorRow.childCount - 1) as ColorWell).tag = "editor_color_well"
        field(
            "学分",
            R.drawable.ic_outline_info_24,
            if (draft.credit == 0.0) "选填" else draft.credit.toString(),
        ) { label ->
            editTextDialog("学分", if (draft.credit == 0.0) "" else draft.credit.toString()) {
                val n = if (it.isBlank()) 0.0 else it.toDouble()
                require(n.isFinite() && n >= 0) { "请输入有效学分" }
                draft.credit = n
                label.text = if (n == 0.0) "选填" else n.toString()
            }
        }
        draft.meetings.forEachIndexed { index, m ->
            val segment = row().apply { setPadding(dp(14), dp(12), dp(10), dp(8)) }
            segment.addView(
                text("时段 ${index+1}", 12f, 0xff85878f.toInt()),
                LinearLayout.LayoutParams(0, dp(36), 1f),
            )
            segment.addView(
                text("复制", 13f, IOS_ACCENT).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "复制时间段 ${index+1}"
                    setOnClickListener {
                        draft.meetings.add(m.copy())
                        bindForm()
                        updateSave()
                    }
                },
                LinearLayout.LayoutParams(dp(50), dp(36)),
            )
            segment.addView(
                text("删除", 13f, 0xff202128.toInt()).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "删除时间段 ${index+1}"
                    setOnClickListener {
                        draft.meetings.removeAt(index)
                        bindForm()
                        updateSave()
                    }
                },
                LinearLayout.LayoutParams(dp(50), dp(36)),
            )
            form.addView(segment)
            field("周数", R.drawable.ic_twotone_event_note_24, "第${Rules.weekText(m)}") { label ->
                    chooseWeeks(m) { label.text = "第${Rules.weekText(m)}" }
                }
                .id = R.id.et_weeks
            field(
                    "节数",
                    R.drawable.ic_twotone_access_time_24,
                    "周${Rules.dayNames[m.day-1]} 第${m.startNode}-${m.startNode+m.step-1}节",
                ) { label ->
                    chooseNodes(m) {
                        label.text =
                            "周${Rules.dayNames[m.day-1]} 第${m.startNode}-${m.startNode+m.step-1}节"
                    }
                }
                .id = R.id.et_time
            val clocks = mutableListOf<View>()
            val clockLabels = mutableListOf<TextView>()
            form.toggle("自定义时间", m.ownTime) { enabled ->
                m.ownTime = enabled
                if (enabled) {
                    if (m.startTime.isBlank())
                        m.startTime =
                            data.times.getOrNull(m.startNode - 1)?.first?.takeIf { it.isNotBlank() }
                                ?: "08:00"
                    if (m.endTime.isBlank())
                        m.endTime =
                            data.times.getOrNull(m.startNode + m.step - 2)?.second?.takeIf {
                                it.isNotBlank()
                            } ?: "09:50"
                }
                clockLabels.getOrNull(0)?.text = m.startTime
                clockLabels.getOrNull(1)?.text = m.endTime
                clocks.forEach { it.visibility = if (enabled) View.VISIBLE else View.GONE }
            }
            val start =
                field(
                    "上课时间",
                    R.drawable.ic_twotone_access_time_24,
                    m.startTime.ifBlank { "08:00" },
                ) { label ->
                    pickTime(m.startTime) {
                        m.startTime = it
                        label.text = it
                    }
                }
            clocks.add(start.parent as View)
            clockLabels.add(start)
            val end =
                field(
                    "下课时间",
                    R.drawable.ic_twotone_access_time_24,
                    m.endTime.ifBlank { "09:50" },
                ) { label ->
                    pickTime(m.endTime) {
                        m.endTime = it
                        label.text = it
                    }
                }
            clocks.add(end.parent as View)
            clockLabels.add(end)
            clocks.forEach { it.visibility = if (m.ownTime) View.VISIBLE else View.GONE }
            field("教室", R.drawable.ic_outline_location_on_24, m.room) { label ->
                editTextDialog("上课地点", m.room) {
                    m.room = it
                    label.text = it.ifBlank { "选填" }
                }
            }
            field("老师", R.drawable.ic_outline_person_outline_24, m.teacher) { label ->
                editTextDialog("授课老师", m.teacher) {
                    m.teacher = it
                    label.text = it.ifBlank { "选填" }
                }
            }
        }
        form.section("课程备注")
        field("备注", R.drawable.ic_twotone_event_note_24, draft.note) { label ->
            editTextDialog("备注", draft.note, true) {
                draft.note = it
                label.text = it.ifBlank { "选填" }
            }
        }
        form.addView(
            text("＋ 添加时间段", 15f, IOS_ACCENT, true).apply {
                gravity = Gravity.CENTER
                contentDescription = "添加时间段"
                setOnClickListener {
                    draft.meetings.add(Meeting(endWeek = data.table.maxWeek))
                    bindForm()
                    updateSave()
                }
            },
            LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(18) },
        )
        body.requestFocus()
    }
    bindForm()
    updateSave()
    save.setOnClickListener {
        runCatching { Rules.validate(draft, data.table.nodes, data.table.maxWeek) }
            .onFailure { error(it) }
            .onSuccess {
                val copy = draft.copy(meetings = draft.meetings.map { it.copy() }.toMutableList())
                val table = data.table
                val id = editingId
                saving = true
                updateSave()
                lifecycleScope.launch {
                    runCatching { vm.repository.saveCourse(table, copy, id) }
                        .onSuccess {
                            sheet.setOnDismissListener(null)
                            sheet.dismiss()
                            editorSheet = null
                            screen = "schedule"
                            history.clear()
                            draft = CourseDraft()
                            editingId = 0
                            clearGridSelection()
                            vm.reload()
                            com.itimetable.lab.integration.SystemRefresh.update(
                                this@showReferenceEditor
                            )
                        }
                        .onFailure {
                            saving = false
                            updateSave()
                            error(it)
                        }
                }
            }
    }
    sheet.setOnDismissListener {
        editorSheet = null
        if (screen == "editor" && !isFinishing && !isChangingConfigurations) {
            screen = history.lastOrNull() ?: "schedule"
            if (history.isNotEmpty()) history.removeAt(history.lastIndex)
            draft = CourseDraft()
            editingId = 0
            clearGridSelection()
            render()
        }
    }
    applyGlassSheet(sheet, body)
    sheet.present()
}
