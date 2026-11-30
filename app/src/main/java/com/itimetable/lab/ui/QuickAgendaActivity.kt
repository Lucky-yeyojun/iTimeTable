package com.itimetable.lab.ui

import android.graphics.Color
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.*
import com.google.gson.Gson
import com.itimetable.lab.LabApplication
import com.itimetable.lab.R
import com.itimetable.lab.domain.*
import com.itimetable.lab.integration.SystemRefresh
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** A separate floating task: the launcher stays behind the editor, MainActivity is never opened. */
class QuickAgendaActivity : AppCompatActivity() {
    class DraftModel : ViewModel() {
        var draft: AgendaDraft? = null
        var initial: AgendaDraft? = null
        val saving = MutableStateFlow(false)
        val result = MutableStateFlow<Long?>(null)
        val failure = MutableStateFlow<String?>(null)

        fun save(application: LabApplication) {
            if (saving.value || result.value != null) return
            val value = draft?.copy() ?: return
            try {
                AgendaRules.validate(value)
            } catch (e: Exception) {
                failure.value = e.message ?: "请检查日程内容"
                return
            }
            saving.value = true
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val id = application.repository.saveAgenda(value)
                    // A refresh failure must not invite a second insert of an already saved event.
                    runCatching { SystemRefresh.update(application) }
                    result.value = id
                } catch (e: Exception) {
                    failure.value = e.message ?: "保存失败，请重试"
                } finally {
                    saving.value = false
                }
            }
        }
    }

    private val model by viewModels<DraftModel>()
    private val gson = Gson()
    private val pickers by lazy { QuickAgendaPickers(this) }
    private lateinit var save: TextView
    private lateinit var errorText: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (model.draft == null) {
            val date =
                runCatching { LocalDate.parse(intent.getStringExtra("agendaDate")) }
                    .getOrNull()
                    ?.takeIf { it.year in 1900..2200 } ?: LocalDate.now()
            model.draft =
                state?.getString("quickDraft")?.let {
                    runCatching { gson.fromJson(it, AgendaDraft::class.java) }.getOrNull()
                } ?: AgendaRules.newDraft(date)
            model.initial =
                state?.getString("quickInitial")?.let {
                    runCatching { gson.fromJson(it, AgendaDraft::class.java) }.getOrNull()
                } ?: model.draft!!.copy()
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = dismissEditor()
            },
        )
        setFinishOnTouchOutside(false)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        lifecycleScope.launch {
            val snapshot =
                withContext(Dispatchers.IO) {
                    (application as LabApplication).repository.snapshot()
                }
            val mode =
                when (snapshot.settings["theme"]) {
                    "浅色" -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                    "深色" -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                    else -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
            if (delegate.localNightMode != mode) delegate.localNightMode = mode
            val tags = snapshot.agendaTags
            if (isFinishing) return@launch
            val d = model.draft!!
            val body = column().apply { setPadding(dp(20), dp(12), dp(20), dp(18)) }
            val header = row()
            header.addView(
                text("新建日程", 21f, Color.BLACK, true),
                LinearLayout.LayoutParams(0, dp(48), 1f),
            )
            header.addView(
                text("取消", 15f, IOS_ACCENT).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "取消新建日程"
                    setOnClickListener { dismissEditor() }
                },
                LinearLayout.LayoutParams(dp(52), dp(48)),
            )
            body.addView(header)
            val (titleBox, title) = input("日程名称", d.title)
            title.contentDescription = "日程名称"
            title.doAfterTextChanged { d.title = it.toString() }
            body.addView(titleBox)
            val (locationBox, location) = input("位置（选填）", d.location)
            location.contentDescription = "日程位置"
            location.doAfterTextChanged { d.location = it.toString() }
            body.addView(locationBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            fun option(
                parent: LinearLayout,
                name: String,
                value: () -> String,
                choose: (TextView) -> Unit,
            ): TextView {
                return text(rowLabel(name, value()), 15f).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    contentDescription = name
                    setPadding(dp(8), 0, dp(8), 0)
                    setOnClickListener { choose(this) }
                    parent.addView(this, LinearLayout.LayoutParams(-1, dp(46)))
                }
            }
            val dates =
                column().apply {
                    background =
                        rounded(
                            if (darkTheme()) 0xff25262d.toInt() else Color.WHITE,
                            dp(18).toFloat(),
                        )
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                }
            fun capsule(value: String, description: String) =
                text(value, 13f, IOS_ACCENT).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    minHeight = dp(42)
                    background =
                        rounded(
                            if (darkTheme()) 0xff3d3e47.toInt() else 0xfff0f0f4.toInt(),
                            dp(18).toFloat(),
                        )
                    contentDescription = description
                }
            fun bindDates() {
                dates.removeAllViews()
                for (start in listOf(true, false)) {
                    if (!start)
                        dates.addView(
                            View(this@QuickAgendaActivity).apply {
                                setBackgroundColor(
                                    if (darkTheme()) 0xff3c3e47.toInt() else 0xffe7e8ec.toInt()
                                )
                            },
                            LinearLayout.LayoutParams(-1, 1),
                        )
                    val name = if (start) "开始" else "结束"
                    val date = LocalDate.parse(if (start) d.startDate else d.endDate)
                    val line = row().apply { setPadding(0, dp(4), 0, dp(4)) }
                    line.addView(text(name, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                    val controls =
                        if (resources.configuration.fontScale > 1.35f) column() else row()
                    val datePill =
                        capsule(
                            date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d")),
                            "$name" + "日期 日期选择",
                        )
                    datePill.setOnClickListener {
                        pickers.date(datePill, date) { selected ->
                            if (start) {
                                d.startDate = selected.toString()
                                if (LocalDate.parse(d.endDate) < selected)
                                    d.endDate = selected.toString()
                            } else d.endDate = selected.toString()
                            bindDates()
                        }
                    }
                    controls.addView(datePill)
                    if (!d.allDay) {
                        val timePill =
                            capsule(if (start) d.startTime else d.endTime, "$name" + "时间 时间选择")
                        timePill.setOnClickListener {
                            pickers.time(
                                timePill,
                                "$name" + "时间",
                                if (start) d.startTime else d.endTime,
                            ) { value ->
                                if (start) d.startTime = value else d.endTime = value
                                bindDates()
                            }
                        }
                        controls.addView(
                            timePill,
                            LinearLayout.LayoutParams(-2, -2).apply {
                                if (resources.configuration.fontScale > 1.35f) topMargin = dp(6)
                                else marginStart = dp(6)
                            },
                        )
                    }
                    line.addView(controls)
                    dates.addView(line, LinearLayout.LayoutParams(-1, -2))
                }
            }
            body.toggle("全天", d.allDay) { checked ->
                d.allDay = checked
                bindDates()
            }
            bindDates()
            body.addView(
                dates,
                LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = dp(8)
                    bottomMargin = dp(8)
                },
            )
            option(body, "重复", { AgendaRules.repeats[d.repeat].orEmpty() }) { label ->
                LabDialogBuilder(this@QuickAgendaActivity)
                    .setTitle("重复")
                    .setSingleChoiceItems(
                        AgendaRules.repeats.values.toTypedArray(),
                        AgendaRules.repeats.keys.indexOf(d.repeat),
                    ) { dialog, n ->
                        d.repeat = AgendaRules.repeats.keys.elementAt(n)
                        label.text = rowLabel("重复", AgendaRules.repeats[d.repeat].orEmpty())
                        dialog.dismiss()
                    }
                    .show()
            }
            option(body, "分类", { tags.firstOrNull { it.id == d.tagId }?.name ?: "无分类" }) { label ->
                LabDialogBuilder(this@QuickAgendaActivity)
                    .setTitle("分类")
                    .setSingleChoiceItems(
                        (listOf("无分类") + tags.map { it.name }).toTypedArray(),
                        tags.indexOfFirst { it.id == d.tagId } + 1,
                    ) { dialog, n ->
                        d.tagId = tags.getOrNull(n - 1)?.id
                        label.text = rowLabel("分类", tags.getOrNull(n - 1)?.name ?: "无分类")
                        dialog.dismiss()
                    }
                    .show()
            }
            errorText =
                text("", 13f, 0xffd64055.toInt()).apply {
                    visibility = View.GONE
                    setPadding(dp(8), dp(4), dp(8), dp(8))
                }
            val panel =
                column().apply {
                    background = rounded(pageColor(), dp(26).toFloat())
                    addView(
                        InsetScrollView(this@QuickAgendaActivity).apply { addView(body) },
                        LinearLayout.LayoutParams(-1, 0, 1f),
                    )
                    addView(
                        column().apply {
                            setPadding(dp(20), dp(8), dp(20), dp(18))
                            addView(errorText)
                            save =
                                button("添加日程") {
                                    model.failure.value = null
                                    model.save(application as LabApplication)
                                }
                            addView(save, LinearLayout.LayoutParams(-1, dp(48)))
                        }
                    )
                }
            val metrics = resources.displayMetrics
            val height = minOf(dp(664), (metrics.heightPixels * .82f).toInt())
            setContentView(panel, android.view.ViewGroup.LayoutParams(-1, height))
            window.setLayout(minOf(dp(420), metrics.widthPixels - dp(32)), -2)
            window.setGravity(Gravity.CENTER)
            lifecycleScope.launch {
                model.saving.collect { busy ->
                    save.isEnabled = !busy
                    save.text = if (busy) "正在保存…" else "添加日程"
                }
            }
            lifecycleScope.launch {
                model.failure.collect { message ->
                    errorText.text = message
                    errorText.visibility = if (message == null) View.GONE else View.VISIBLE
                }
            }
            lifecycleScope.launch {
                model.result.collect { id ->
                    if (id != null) {
                        Toast.makeText(this@QuickAgendaActivity, "日程已添加", Toast.LENGTH_SHORT).show()
                        finishAndRemoveTask()
                    }
                }
            }
        }
    }

    private fun rowLabel(name: String, value: String) =
        getString(R.string.quick_agenda_row, name, value)

    private fun dismissEditor() {
        if (pickers.dismiss()) return
        if (model.saving.value) return
        if (model.draft == model.initial) finishAndRemoveTask()
        else
            LabDialogBuilder(this)
                .setTitle("放弃未保存的日程？")
                .setNegativeButton("继续编辑", null)
                .setPositiveButton("放弃") { _, _ -> finishAndRemoveTask() }
                .show()
    }

    override fun onDestroy() {
        pickers.dismiss()
        super.onDestroy()
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("quickDraft", gson.toJson(model.draft))
        out.putString("quickInitial", gson.toJson(model.initial))
        super.onSaveInstanceState(out)
    }
}
