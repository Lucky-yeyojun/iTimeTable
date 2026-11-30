package com.itimetable.lab.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.itimetable.lab.LabApplication
import com.itimetable.lab.integration.*
import kotlinx.coroutines.*

/** Standard host configuration with a visible sample and type-specific options. */
class WidgetConfigActivity : AppCompatActivity() {
    internal var surfaceOptions = SurfaceOptions()
    private var pinToken = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id =
            intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
        val pinChoice =
            WidgetCatalog.choices.firstOrNull {
                it.provider.name == intent.getStringExtra("pinProvider")
            }
        val pin = id == AppWidgetManager.INVALID_APPWIDGET_ID && pinChoice != null
        pinToken =
            savedInstanceState?.getString("pinToken") ?: java.util.UUID.randomUUID().toString()
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID && !pin) {
            finish()
            return
        }
        val choice =
            pinChoice
                ?: WidgetCatalog.forProvider(
                    AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className
                )
        val repository = (application as LabApplication).repository
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) { repository.snapshot() }
            val mode =
                when (data.settings["theme"]) {
                    "浅色" -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
                    "深色" -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
                    else -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
            if (delegate.localNightMode != mode) delegate.localNightMode = mode
            if (isFinishing) return@launch
            tintWindowControls(window)
            surfaceOptions =
                SurfaceOptions(
                    data.settings["liquidGlass"] != "false",
                    data.settings["reduceTransparency"] == "true",
                    data.settings["reduceMotion"] == "true",
                )
            val body =
                column().apply {
                    setPadding(dp(20), dp(32), dp(20), dp(24))
                    setBackgroundColor(pageColor())
                }
            body.addView(text(choice.label, 22f))
            body.addView(
                text(
                        if (choice.provider == WeekWidget::class.java) "所选课表预览 · 支持桌面拉伸"
                        else "示例预览 · 可在桌面横向、纵向拉伸",
                        13f,
                    )
                    .apply { setPadding(0, dp(12), 0, dp(8)) }
            )
            val preview =
                ImageView(this@WidgetConfigActivity).apply {
                    if (choice.provider == WeekWidget::class.java)
                        setImageBitmap(Widgets.render(data, 0))
                    else if (
                        choice.provider ==
                            com.itimetable.lab.integration.AgendaWeekWidget::class.java
                    )
                        setImageBitmap(
                            com.itimetable.lab.integration.AgendaWeekWidgets.preview(data)
                        )
                    else setImageResource(choice.preview)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = choice.label + "示例预览"
                }
            body.addView(preview, LinearLayout.LayoutParams(-1, dp(300)))
            var previewJob: Job? = null
            var selectedTableIndex =
                data.tables
                    .indexOfFirst {
                        it.id ==
                            (data.settings["widget.$id.table"]?.toLongOrNull() ?: data.table.id)
                    }
                    .coerceAtLeast(0)
            if (!choice.agenda) {
                body.addView(text("绑定课表", 14f).apply { setPadding(0, dp(16), 0, dp(8)) })
                fun updatePreview(position: Int) {
                    if (choice.provider != WeekWidget::class.java) return
                    val selected = data.tables[position]
                    previewJob?.cancel()
                    previewJob =
                        lifecycleScope.launch {
                            val image =
                                withContext(Dispatchers.IO) {
                                    Widgets.render(
                                        data.copy(
                                            table = selected,
                                            style = repository.style(selected),
                                            times =
                                                repository.times(
                                                    data.timeTables.firstOrNull {
                                                        it.id == selected.timeTableId
                                                    }
                                                ),
                                            courses = repository.dao.courses(selected.id),
                                        ),
                                        0,
                                    )
                                }
                            preview.setImageBitmap(image)
                        }
                }
                val selector =
                    text(data.tables[selectedTableIndex].name + "  ⌄", 16f).apply {
                        contentDescription = "选择绑定课表"
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(10), dp(16), dp(10))
                        background =
                            rounded(
                                if (darkTheme()) 0xff25262d.toInt()
                                else android.graphics.Color.WHITE,
                                dp(18).toFloat(),
                            )
                        minHeight = dp(52)
                    }
                selector.setOnClickListener {
                    LabDialogBuilder(this@WidgetConfigActivity)
                        .setTitle("绑定课表")
                        .setSingleChoiceItems(
                            data.tables.map { it.name }.toTypedArray(),
                            selectedTableIndex,
                        ) { dialog, position ->
                            selectedTableIndex = position
                            selector.text = data.tables[position].name + "  ⌄"
                            selector.actionTick()
                            updatePreview(position)
                            dialog.dismiss()
                        }
                        .setNegativeButton("取消", null)
                        .show()
                }
                body.addView(selector, LinearLayout.LayoutParams(-1, -2))
                updatePreview(selectedTableIndex)
            } else body.addView(text("显示本机日程；单日日程可切换日期、在桌面弹窗新增。默认隐藏已完成项，可在日程设置中开启。", 13f))
            val dark =
                com.google.android.material.checkbox
                    .MaterialCheckBox(this@WidgetConfigActivity)
                    .apply {
                        text = "深色背景"
                        isChecked = data.settings["widget.$id.dark"] == "true"
                    }
            if (choice.provider != WeekWidget::class.java) body.addView(dark)
            else body.addView(text("周课表同步所选课表的外观和时间，目标 3×3，支持双向拉伸；实际最小格数由桌面决定。", 13f))
            val addButton =
                button(if (pin) "添加到桌面" else "添加组件") {
                    val tableChoice =
                        if (choice.agenda) null else data.tables[selectedTableIndex].id
                    val darkChoice = dark.isChecked
                    if (pin) {
                        pinToken = java.util.UUID.randomUUID().toString()
                        val requested =
                            WidgetPinning.request(
                                this@WidgetConfigActivity,
                                choice,
                                tableChoice,
                                darkChoice,
                                pinToken,
                            )
                        if (!requested) showManualWidgetHelp()
                        else
                            Toast.makeText(
                                    this@WidgetConfigActivity,
                                    "已请求桌面确认；若未弹出，请点下方手动添加方式",
                                    Toast.LENGTH_LONG,
                                )
                                .show()
                        return@button
                    }
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            tableChoice?.let {
                                repository.setting("widget.$id.table", it.toString())
                            }
                            repository.setting("widget.$id.dark", darkChoice.toString())
                            SystemRefresh.update(this@WidgetConfigActivity)
                        }
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                        )
                        finish()
                    }
                }
            if (pin) {
                lifecycleScope.launch {
                    this@WidgetConfigActivity.repeatOnLifecycle(
                        androidx.lifecycle.Lifecycle.State.STARTED
                    ) {
                        WidgetPinning.added.collect { event ->
                            if (event?.token == pinToken) {
                                Toast.makeText(
                                        this@WidgetConfigActivity,
                                        "已添加桌面小组件",
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                                finish()
                            }
                        }
                    }
                }
            }
            setContentView(
                column().apply {
                    setBackgroundColor(pageColor())
                    addView(
                        InsetScrollView(this@WidgetConfigActivity).apply {
                            isFillViewport = true
                            addView(body)
                        },
                        LinearLayout.LayoutParams(-1, 0, 1f),
                    )
                    addView(
                        column().apply {
                            setPadding(dp(20), dp(8), dp(20), dp(24))
                            addView(addButton, LinearLayout.LayoutParams(-1, dp(46)))
                            if (pin)
                                addView(
                                    text("手动添加方式", 14f, IOS_ACCENT).apply {
                                        gravity = android.view.Gravity.CENTER
                                        setOnClickListener { showManualWidgetHelp() }
                                    },
                                    LinearLayout.LayoutParams(-1, dp(44)),
                                )
                        },
                        LinearLayout.LayoutParams(-1, -2),
                    )
                }
            )
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("pinToken", pinToken)
    }

    private fun showManualWidgetHelp() {
        LabDialogBuilder(this)
            .setTitle("手动添加桌面小组件")
            .setMessage(
                "长按桌面空白处，打开小组件列表，找到 iTimeTable。部分系统把入口放在“原子组件”或“Android 组件”中。若桌面已锁定，请先解锁桌面布局。"
            )
            .setNegativeButton("返回", null)
            .setPositiveButton("前往桌面") { _, _ ->
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            }
            .show()
    }
}
