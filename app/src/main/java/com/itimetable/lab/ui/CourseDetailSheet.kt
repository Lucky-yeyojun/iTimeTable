package com.itimetable.lab.ui

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.R
import com.itimetable.lab.data.FullCourse
import com.itimetable.lab.data.saveSmartCourse
import com.itimetable.lab.domain.Meeting
import com.itimetable.lab.domain.Rules

internal fun MainActivity.showCourseSheet(full: FullCourse, focus: Meeting? = null) {
    data.importNotes.firstOrNull { it.courseId == full.course.id }?.let { note ->
        val source = runCatching { com.google.gson.Gson().fromJson(note.payload, com.itimetable.lab.domain.SmartCourse::class.java) }.getOrNull()
        if (source != null && com.itimetable.lab.domain.SmartImport.review(source).pending.isNotEmpty()) {
            editSmartCourse(source) { edited ->
                vm.change { saveSmartCourse(data.table, full.course.id, edited) }
            }
            return
        }
    }
    val course = full.course
    val sheet = GuardedBottomSheetDialog(this)
    val body = column().apply { setPadding(dp(14), dp(8), dp(14), dp(20)) }
    body.addView(
        View(this).apply { background = rounded(0xffbfc2ca.toInt(), dp(2).toFloat()) },
        LinearLayout.LayoutParams(dp(32), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(14)
        },
    )
    val card =
        column().apply {
            background =
                rounded(
                    if (darkTheme()) 0xdd252731.toInt() else 0xdcffffff.toInt(),
                    dp(25).toFloat(),
                )
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }
    body.addView(card)
    val heading = row()
    heading.addView(
        View(this).apply {
            background =
                rounded(
                    runCatching { Color.parseColor(course.color) }.getOrDefault(IOS_ACCENT),
                    dp(2).toFloat(),
                )
        },
        LinearLayout.LayoutParams(dp(4), dp(20)).apply { rightMargin = dp(14) },
    )
    heading.addView(
        text(course.name, 19f, 0xff202128.toInt(), true),
        LinearLayout.LayoutParams(0, -2, 1f),
    )
    card.addView(heading, LinearLayout.LayoutParams(-1, dp(46)))
    card.addView(
        View(this).apply {
            setBackgroundColor(if (darkTheme()) 0xff454751.toInt() else 0xffe6e7ec.toInt())
        },
        LinearLayout.LayoutParams(-1, 1).apply {
            topMargin = dp(6)
            bottomMargin = dp(8)
        },
    )
    val maxInfoHeight =
        (resources.displayMetrics.heightPixels -
                systemBarInsets.top -
                systemBarInsets.bottom -
                dp(210))
            .coerceAtLeast(dp(160))
    val infoScroll =
        object : InsetScrollView(this) {
                override fun onMeasure(w: Int, h: Int) {
                    super.onMeasure(
                        w,
                        View.MeasureSpec.makeMeasureSpec(maxInfoHeight, View.MeasureSpec.AT_MOST),
                    )
                }
            }
            .apply { isVerticalScrollBarEnabled = false }
    val info = column()
    infoScroll.addView(info)
    card.addView(infoScroll, LinearLayout.LayoutParams(-1, -2))
    fun detail(icon: Int, value: String) {
        val line = row().apply { setPadding(0, dp(10), 0, dp(10)) }
        line.addView(
            ImageView(this).apply {
                setImageResource(icon)
                setColorFilter(if (darkTheme()) 0xff959baa.toInt() else 0xffafb2ba.toInt())
            },
            LinearLayout.LayoutParams(dp(19), dp(19)).apply { rightMargin = dp(13) },
        )
        line.addView(text(value, 14.5f, 0xff202128.toInt()), LinearLayout.LayoutParams(0, -2, 1f))
        info.addView(line, LinearLayout.LayoutParams(-1, -2))
    }
    full.sessions
        .filter { focus == null || it.meeting == focus }
        .forEachIndexed { index, session ->
            val m = session.meeting
            if (index > 0)
                info.addView(
                    View(this).apply { setBackgroundColor(0x166e7588) },
                    LinearLayout.LayoutParams(-1, 1).apply {
                        topMargin = dp(6)
                        bottomMargin = dp(6)
                    },
                )
            detail(R.drawable.ic_twotone_event_note_24, "第${Rules.weekText(m)}")
            val start =
                if (m.ownTime) m.startTime
                else data.times.getOrNull(m.startNode - 1)?.first.orEmpty()
            val end =
                if (m.ownTime) m.endTime
                else data.times.getOrNull(m.startNode + m.step - 2)?.second.orEmpty()
            detail(
                R.drawable.ic_twotone_access_time_24,
                "周${Rules.dayNames[m.day-1]}  第${m.startNode}-${m.startNode+m.step-1}节" +
                    (if (start.isNotBlank() && end.isNotBlank()) "  $start–$end" else ""),
            )
            detail(R.drawable.ic_outline_location_on_24, m.room.ifBlank { "未填写地点" })
            detail(R.drawable.ic_outline_person_outline_24, m.teacher.ifBlank { "未填写教师" })
        }
    detail(R.drawable.ic_outline_info_24, if (course.credit > 0) "${course.credit} 学分" else "无学分")
    val key = "courseNote.${course.id}.$selectedWeek"
    var weekly = true
    var weekNote = data.settings[key] ?: course.note
    var globalNote = course.note
    val initialWeek = weekNote
    var binding = false
    var deleted = false
    val scopes =
        row().apply {
            gravity = Gravity.END
            setPadding(0, dp(6), 0, dp(6))
        }
    info.addView(scopes)
    val note =
        EditText(this).apply {
            hint = "填写备注"
            contentDescription = "课程备注"
            textSize = 14f
            minLines = 1
            maxLines = 3
            setTextColor(ink(0xff202128.toInt()))
            setHintTextColor(0xffa9acb6.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(1), dp(6), dp(1), dp(10))
            setText(weekNote)
        }
    fun rememberNote() {
        if (weekly) weekNote = note.text.toString() else globalNote = note.text.toString()
    }
    val scopeViews = mutableListOf<TextView>()
    fun updateScopes() {
        scopeViews.forEachIndexed { index, view ->
            val selected = if (index == 0) weekly else !weekly
            view.background =
                rounded(
                    if (selected) {
                        if (darkTheme()) 0xff41434e.toInt() else 0xfff0f1f5.toInt()
                    } else Color.TRANSPARENT,
                    dp(9).toFloat(),
                )
            view.setTextColor(if (selected) ink(0xff202128.toInt()) else 0xff999ca6.toInt())
        }
    }
    listOf("仅本周", "所有周").forEachIndexed { index, label ->
        val segment =
            text(label, 12f).apply {
                gravity = Gravity.CENTER
                setPadding(dp(11), dp(7), dp(11), dp(7))
                setOnClickListener {
                    rememberNote()
                    weekly = index == 0
                    binding = true
                    note.setText(if (weekly) weekNote else globalNote)
                    binding = false
                    updateScopes()
                }
            }
        scopeViews.add(segment)
        scopes.addView(segment)
    }
    updateScopes()
    info.addView(note, LinearLayout.LayoutParams(-1, -2))
    note.doAfterTextChanged { if (!binding) rememberNote() }
    val actions = row()
    fun action(label: String, icon: Int? = null, call: () -> Unit): View =
        if (icon == null)
            text(label, 15f, 0xff202128.toInt(), true).apply {
                gravity = Gravity.CENTER
                background =
                    rounded(
                        if (darkTheme()) 0xff363944.toInt() else 0xfff1f2f6.toInt(),
                        dp(14).toFloat(),
                    )
                setOnClickListener { call() }
            }
        else
            this.icon(icon, label, call).apply {
                background =
                    rounded(
                        if (darkTheme()) 0xff363944.toInt() else 0xfff1f2f6.toInt(),
                        dp(14).toFloat(),
                    )
                setColorFilter(if (label == "删除课程") IOS_ACCENT else ink(0xff202128.toInt()))
            }
    actions.addView(
        action("编辑") {
            rememberNote()
            editingId = course.id
            draft = full.draft().apply { this.note = globalNote }
            sheet.dismiss()
            navigate("editor")
        },
        LinearLayout.LayoutParams(0, dp(44), 1f),
    )
    actions.addView(
        action("复制课程", R.drawable.ic_twotone_file_copy_24) {
            rememberNote()
            val copy =
                full.draft().apply {
                    name += "（副本）"
                    this.note = globalNote
                }
            val table = data.table
            sheet.dismiss()
            vm.change { saveCourse(table, copy) }
            toast("已复制课程")
        },
        LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) },
    )
    actions.addView(
        action("删除课程", R.drawable.ic_outline_delete_outline_24) {
            LabDialogBuilder(this)
                .setTitle("删除课程？")
                .setMessage("将删除「${course.name}」及其全部时间段。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除") { _, _ ->
                    deleted = true
                    sheet.dismiss()
                    vm.change {
                        dao.deleteCourse(course.id)
                        removeSettingsWithPrefix("courseNote.${course.id}.")
                    }
                }
                .show()
        },
        LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) },
    )
    card.addView(actions, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
    sheet.setOnDismissListener {
        rememberNote()
        if (!deleted && (weekNote != initialWeek || globalNote != course.note))
            vm.change {
                if (weekNote != initialWeek) setting(key, weekNote)
                if (globalNote != course.note)
                    dao.courses(course.tableId)
                        .find { it.course.id == course.id }
                        ?.let { dao.update(it.course.copy(note = globalNote)) }
            }
    }
    applyGlassSheet(sheet, body)
    sheet.show()
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
}
