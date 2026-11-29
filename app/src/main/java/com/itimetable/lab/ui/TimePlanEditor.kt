package com.itimetable.lab.ui

import android.text.InputType
import android.view.*
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.transition.ChangeBounds
import androidx.transition.TransitionManager
import com.itimetable.lab.data.TimeTable
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.SystemRefresh
import kotlinx.coroutines.*

internal fun MainActivity.showTimePlanEditor(table: TimeTable) {
    val maxCount =
        data.tables.filter { it.timeTableId == table.id }.maxOfOrNull { it.nodes }
            ?: data.table.nodes
    val initial =
        runCatching {
                vm.repository.gson.fromJson(table.scheduleJson, TimePlan::class.java)?.also {
                    TimePlanning.generate(it)
                }
            }
            .getOrNull() ?: TimePlanning.infer(data.times, table.courseLen, maxCount)
    var draft = initial
    val invalid = mutableSetOf<String>()
    val (dialog, body) = iosSheet("课程时间与课间设置")
    (dialog as GuardedBottomSheetDialog).apply {
        trackInputChanges = false
        hasUnsavedChanges = { draft != initial || invalid.isNotEmpty() }
    }
    val form = column()
    val scroll =
        InsetScrollView(this).apply {
            tag = "time_plan_scroll"
            addView(form)
        }
    body.addView(
        scroll,
        LinearLayout.LayoutParams(
            -1,
            (resources.displayMetrics.heightPixels * .68f).toInt() - dp(112),
        ),
    )
    val apply = button("应用时间配置") {}
    body.addView(apply, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10) })
    val preview = column().apply { tag = "time_plan_preview" }
    val status = text("", 12f, 0xff858995.toInt())

    var lunchSection: LinearLayout? = null
    var afternoonSection: LinearLayout? = null

    fun updatePreview() {
        val lunchActive = draft.morning < draft.count
        val afternoonActive = draft.afternoon > 0 && draft.morning + draft.afternoon < draft.count
        listOf(lunchSection to lunchActive, afternoonSection to afternoonActive).forEach {
            (section, active) ->
            val visibility = if (active) View.VISIBLE else View.GONE
            if (section != null && section.visibility != visibility) {
                if (!glassScene.reducedMotion)
                    TransitionManager.beginDelayedTransition(form, ChangeBounds().setDuration(200))
                section.visibility = visibility
            }
        }
        preview.removeAllViews()
        val effectiveInvalid =
            invalid.filter {
                when {
                    it.startsWith("午休") -> lunchActive
                    it.startsWith("下午休息") -> afternoonActive
                    else -> true
                }
            }
        val result = runCatching {
            require(effectiveInvalid.isEmpty()) { "请填写有效的时长与节数" }
            TimePlanning.generate(draft)
        }
        apply.isEnabled = result.isSuccess
        apply.alpha = if (result.isSuccess) 1f else .45f
        status.text = result.exceptionOrNull()?.message ?: "预览 · ${draft.count} 节，保存后同步使用此时间表的课表与组件"
        status.setTextColor(if (result.isSuccess) 0xff858995.toInt() else 0xffd64d61.toInt())
        result.getOrNull()?.forEachIndexed { index, time ->
            preview.addView(
                row().apply {
                    addView(
                        text("第 ${index + 1} 节", 12f, ink(0xff687183.toInt())),
                        LinearLayout.LayoutParams(0, -2, 1f),
                    )
                    addView(
                        text("${time.first} – ${time.second}", 12f, ink(0xff303640.toInt())).apply {
                            tag = "time_plan_period:${index+1}"
                        }
                    )
                },
                LinearLayout.LayoutParams(-1, dp(28)),
            )
        }
    }

    fun numeric(
        group: LinearLayout,
        label: String,
        value: Int,
        min: Int,
        max: Int,
        unit: String = "分钟",
        change: (Int) -> Unit,
    ) {
        group.addView(
            row().apply {
                setPadding(dp(14), 0, dp(14), 0)
                addView(
                    text(label, 14f, ink(0xff262a33.toInt())),
                    LinearLayout.LayoutParams(0, -2, 1f),
                )
                addView(
                    EditText(this@showTimePlanEditor).apply {
                        tag = "time_plan_input:$label"
                        contentDescription = label
                        inputType = InputType.TYPE_CLASS_NUMBER
                        textSize = 14f
                        setTextColor(ink(0xff52617d.toInt()))
                        gravity = Gravity.CENTER
                        setSingleLine()
                        setPadding(dp(4), 0, dp(4), 0)
                        setText(value.toString())
                        doAfterTextChanged { text ->
                            val number = text.toString().toIntOrNull()
                            if (number == null || number !in min..max) {
                                invalid.add(label)
                                error = "$min–$max"
                            } else {
                                invalid.remove(label)
                                error = null
                                change(number)
                            }
                            updatePreview()
                        }
                    },
                    LinearLayout.LayoutParams(dp(54), dp(44)),
                )
                addView(text(unit, 11f, 0xff8b8e98.toInt()), LinearLayout.LayoutParams(dp(26), -2))
            },
            LinearLayout.LayoutParams(-1, dp(48)),
        )
    }

    lateinit var rebuild: (Boolean) -> Unit
    fun rest(
        parent: LinearLayout,
        title: String,
        get: () -> PeriodRest,
        change: (PeriodRest) -> Unit,
    ) {
        val current = get()
        parent.section(title)
        val group = compactGroup(parent).apply { transitionName = "time_plan_rest:$title" }
        compactOption(group, "设置方式", if (current.clock) "按起止时间" else "按时长") { anchor ->
            choiceMenu(anchor, listOf("按时长", "按起止时间"), if (current.clock) 1 else 0) { selected ->
                change(get().copy(clock = selected == 1))
                rebuild(true)
            }
        }
        if (!current.clock)
            numeric(group, "${title}时长", current.minutes, 0, 360) {
                change(get().copy(minutes = it))
            }
        else {
            compactOption(group, "${title}开始", current.start) {
                pickTime(current.start) {
                    change(get().copy(start = it))
                    rebuild(false)
                }
            }
            compactOption(group, "${title}结束", current.end) {
                pickTime(current.end) {
                    change(get().copy(end = it))
                    rebuild(false)
                }
            }
        }
    }

    rebuild = { animate ->
        val y = scroll.scrollY
        if (animate && !glassScene.reducedMotion)
            TransitionManager.beginDelayedTransition(form, ChangeBounds().setDuration(200))
        form.removeAllViews()
        invalid.clear()
        form.section("全天安排")
        val base = compactGroup(form).apply { transitionName = "time_plan_base" }
        compactOption(base, "第一节开始", draft.start) {
            pickTime(draft.start) {
                draft = draft.copy(start = it)
                rebuild(false)
            }
        }
        numeric(base, "全天节数", draft.count, 1, maxCount, "节") { draft = draft.copy(count = it) }
        numeric(base, "单节课时长", draft.courseMinutes, 1, 240) {
            draft = draft.copy(courseMinutes = it)
        }
        numeric(base, "上午节数", draft.morning, 1, maxCount, "节") { draft = draft.copy(morning = it) }
        numeric(base, "下午节数", draft.afternoon, 0, maxCount, "节") {
            draft = draft.copy(afternoon = it)
        }
        form.section("课间间隔")
        val breaks = compactGroup(form).apply { transitionName = "time_plan_breaks" }
        breaks.toggle("区分大小课间", draft.distinguishBreaks) {
            draft = draft.copy(distinguishBreaks = it)
            rebuild(true)
        }
        if (draft.distinguishBreaks) {
            numeric(breaks, "小课间时长", draft.smallMinutes, 0, 180) {
                draft = draft.copy(smallMinutes = it)
            }
            numeric(breaks, "大课间时长", draft.largeMinutes, 0, 180) {
                draft = draft.copy(largeMinutes = it)
            }
            numeric(breaks, "每大节小课数", draft.blockSize, 1, 6, "节") {
                draft = draft.copy(blockSize = it)
            }
        } else
            numeric(breaks, "统一课间时长", draft.unifiedMinutes, 0, 180) {
                draft = draft.copy(unifiedMinutes = it)
            }
        lunchSection =
            column().apply {
                tag = "time_plan_lunch"
                form.addView(this)
            }
        rest(lunchSection!!, "午休", { draft.lunch }) { draft = draft.copy(lunch = it) }
        afternoonSection =
            column().apply {
                tag = "time_plan_afternoon"
                form.addView(this)
            }
        rest(afternoonSection!!, "下午休息", { draft.afternoonRest }) {
            draft = draft.copy(afternoonRest = it)
        }
        form.section("全天时间预览")
        form.addView(status)
        form.addView(preview)
        updatePreview()
        scroll.post { scroll.scrollTo(0, y) }
    }
    rebuild(false)
    apply.setOnClickListener {
        val chosen = draft
        apply.isEnabled = false
        lifecycleScope.launch {
            runCatching {
                    withContext(Dispatchers.IO) {
                        vm.repository.saveTimePlan(table.id, chosen)
                        SystemRefresh.update(this@showTimePlanEditor)
                    }
                }
                .onSuccess {
                    dialog.dismiss()
                    vm.reload()
                    notice("已更新上课时间")
                }
                .onFailure {
                    apply.isEnabled = true
                    error(it)
                }
        }
    }
    dialog.present()
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(dialog.window!!.decorView) {
        _,
        insets ->
        val keyboard = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
        val safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val height =
            minOf(
                    (resources.displayMetrics.heightPixels * .68f).toInt() - dp(112),
                    ((resources.displayMetrics.heightPixels - keyboard - safe.top - safe.bottom) *
                            .9f)
                        .toInt() - dp(130),
                )
                .coerceAtLeast(dp(120))
        if (scroll.layoutParams.height != height)
            scroll.layoutParams = scroll.layoutParams.apply { this.height = height }
        insets
    }
}
