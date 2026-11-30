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

    internal var surfaceOptions = SurfaceOptions()
    internal var popupScene: GlassScene? = null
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
            surfaceOptions =
                SurfaceOptions(
                    snapshot.settings["liquidGlass"] != "false",
                    snapshot.settings["reduceTransparency"] == "true",
                    snapshot.settings["reduceMotion"] == "true",
                )
            val tags = snapshot.agendaTags
            if (isFinishing) return@launch
            val d = model.draft!!
            val body = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
            val header = row()
            header.addView(
                text("新建日程", 18f, Color.BLACK, true).apply { gravity = Gravity.CENTER_VERTICAL },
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
            val gap = dp(12)
            fun group(tagName: String): LinearLayout =
                column().apply {
                    tag = tagName
                    background =
                        rounded(
                            if (darkTheme()) 0xff25262d.toInt() else Color.WHITE,
                            dp(16).toFloat(),
                        )
                    body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
                }
            fun divider(parent: LinearLayout) {
                parent.addView(
                    View(this@QuickAgendaActivity).apply {
                        setBackgroundColor(
                            if (darkTheme()) 0xff3b3d46.toInt() else 0xffe7e8ed.toInt()
                        )
                    },
                    LinearLayout.LayoutParams(-1, 1).apply { setMargins(dp(12), 0, dp(12), 0) },
                )
            }
            val fields = group("quick_fields")
            fun field(hintText: String, description: String, value: String, size: Float): EditText =
                EditText(this@QuickAgendaActivity).apply {
                    hint = tr(hintText)
                    contentDescription = description
                    setText(value)
                    textSize = size
                    setTextColor(ink(0xff202128.toInt()))
                    setHintTextColor(ink(0xff77767f.toInt()))
                    background = null
                    setSingleLine(true)
                    setPadding(dp(12), 0, dp(12), 0)
                    fields.addView(this, LinearLayout.LayoutParams(-1, dp(48)))
                }
            val title = field("日程名称", "日程名称", d.title, 15.5f)
            title.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
            title.doAfterTextChanged { d.title = it.toString() }
            divider(fields)
            val location = field("位置（选填）", "日程位置", d.location, 14f)
            location.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            location.doAfterTextChanged { d.location = it.toString() }
            location.setOnEditorActionListener { _, _, _ ->
                location.clearFocus()
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    .hideSoftInputFromWindow(location.windowToken, 0)
                true
            }
            fun option(
                parent: LinearLayout,
                name: String,
                value: () -> String,
                choose: (TextView) -> Unit,
            ): TextView {
                if (parent.childCount > 0) divider(parent)
                val label =
                    text(value(), 13.5f, ink(0xff61636e.toInt())).apply {
                        gravity = Gravity.END or Gravity.CENTER_VERTICAL
                        maxWidth = dp(160)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }
                parent.addView(
                    row().apply {
                        contentDescription = name
                        setPadding(dp(12), 0, dp(12), 0)
                        addView(text(name, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(label)
                        addView(
                            text("›", 20f, ink(0xff77767f.toInt())).apply {
                                setPadding(dp(8), 0, 0, 0)
                            }
                        )
                        setOnClickListener { choose(label) }
                    },
                    LinearLayout.LayoutParams(-1, dp(48)),
                )
                return label
            }
            val dates = group("quick_dates")
            fun capsule(value: String, description: String): TextView =
                text(value, 12.5f, IOS_ACCENT).apply {
                    contentDescription = description
                    gravity = Gravity.CENTER
                    minHeight = dp(48)
                    minWidth = dp(48)
                    background =
                        android.graphics.drawable.InsetDrawable(
                            rounded(
                                if (darkTheme()) 0xff3d3e47.toInt() else 0xfff0f0f4.toInt(),
                                dp(11).toFloat(),
                            ),
                            0,
                            dp(8),
                            0,
                            dp(8),
                        )
                    setPadding(dp(9), 0, dp(9), 0)
                }
            fun bindDates() {
                dates.removeAllViews()
                val allDayToggle =
                    IosToggle(this@QuickAgendaActivity).apply {
                        contentDescription = "全天"
                        isChecked = d.allDay
                        onCheckedChange = { checked ->
                            d.allDay = checked
                            bindDates()
                        }
                    }
                val allDayRow =
                    row().apply {
                        setPadding(dp(12), 0, dp(8), 0)
                        addView(text("全天", 14f), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(allDayToggle, LinearLayout.LayoutParams(dp(56), dp(48)))
                        setOnClickListener { allDayToggle.performClick() }
                    }
                dates.addView(allDayRow, LinearLayout.LayoutParams(-1, dp(48)))
                for (start in listOf(true, false)) {
                    divider(dates)
                    val name = if (start) "开始" else "结束"
                    val date = LocalDate.parse(if (start) d.startDate else d.endDate)
                    val line =
                        row().apply {
                            setPadding(dp(12), 0, dp(8), 0)
                            minimumHeight = dp(48)
                        }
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
                    controls.addView(datePill, LinearLayout.LayoutParams(-2, dp(48)))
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
            bindDates()
            val options = group("quick_options")
            option(options, "重复", { AgendaRules.repeats[d.repeat].orEmpty() }) { label ->
                LabDialogBuilder(this@QuickAgendaActivity)
                    .setTitle("重复")
                    .setSingleChoiceItems(
                        AgendaRules.repeats.values.toTypedArray(),
                        AgendaRules.repeats.keys.indexOf(d.repeat),
                    ) { dialog, n ->
                        d.repeat = AgendaRules.repeats.keys.elementAt(n)
                        label.text = AgendaRules.repeats[d.repeat].orEmpty()
                        dialog.dismiss()
                    }
                    .show()
            }
            option(options, "分类", { tags.firstOrNull { it.id == d.tagId }?.name ?: "无分类" }) { label
                ->
                LabDialogBuilder(this@QuickAgendaActivity)
                    .setTitle("分类")
                    .setSingleChoiceItems(
                        (listOf("无分类") + tags.map { it.name }).toTypedArray(),
                        tags.indexOfFirst { it.id == d.tagId } + 1,
                    ) { dialog, n ->
                        d.tagId = tags.getOrNull(n - 1)?.id
                        label.text = tags.getOrNull(n - 1)?.name ?: "无分类"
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
                    addView(
                        InsetScrollView(this@QuickAgendaActivity).apply { addView(body) },
                        LinearLayout.LayoutParams(-1, 0, 1f),
                    )
                    addView(
                        column().apply {
                            setPadding(dp(16), dp(4), dp(16), dp(12))
                            addView(errorText)
                            save =
                                button("添加日程") {
                                    save.actionTick()
                                    model.failure.value = null
                                    model.save(application as LabApplication)
                                }
                            addView(save, LinearLayout.LayoutParams(-1, dp(48)))
                        }
                    )
                }
            localizeTree(panel)
            val metrics = resources.displayMetrics
            val editorWidth = minOf(dp(420), metrics.widthPixels - dp(32))
            val widthSpec = View.MeasureSpec.makeMeasureSpec(editorWidth, View.MeasureSpec.EXACTLY)
            val freeSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            body.measure(widthSpec, freeSpec)
            panel.getChildAt(1).measure(widthSpec, freeSpec)
            val naturalHeight = body.measuredHeight + panel.getChildAt(1).measuredHeight
            val height = minOf(naturalHeight, (metrics.heightPixels * .82f).toInt())
            val scene =
                GlassScene(this@QuickAgendaActivity, panel).apply {
                    configure(
                        surfaceOptions.enabled,
                        surfaceOptions.opaque,
                        surfaceOptions.reducedMotion,
                    )
                }
            popupScene = scene
            setContentView(scene, android.view.ViewGroup.LayoutParams(-1, height))
            applyWindowSurface(window, surfaceOptions)
            window.setLayout(editorWidth, -2)
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scene) { _, insets ->
                val occupied =
                    insets.getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.ime() or
                            androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    )
                val available = metrics.heightPixels - occupied.top - occupied.bottom - dp(24)
                val bounded = minOf(height, available.coerceAtLeast(dp(220)))
                if (scene.layoutParams.height != bounded)
                    scene.layoutParams = scene.layoutParams.apply { this.height = bounded }
                insets
            }
            androidx.core.view.ViewCompat.requestApplyInsets(scene)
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
