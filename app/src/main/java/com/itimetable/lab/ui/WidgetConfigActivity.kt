package com.itimetable.lab.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.itimetable.lab.LabApplication
import com.itimetable.lab.integration.*
import kotlinx.coroutines.*

/** Standard host configuration with a visible sample and type-specific options. */
class WidgetConfigActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id =
            intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val choice =
            WidgetCatalog.forProvider(
                AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className
            )
        val repository = (application as LabApplication).repository
        lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) { repository.snapshot() }
            val body =
                column().apply {
                    setPadding(dp(20), dp(32), dp(20), dp(24))
                    setBackgroundColor(pageColor())
                }
            body.addView(text(choice.label, 22f))
            body.addView(text("示例预览 · 可在桌面横向、纵向拉伸", 13f).apply { setPadding(0, dp(12), 0, dp(8)) })
            body.addView(
                ImageView(this@WidgetConfigActivity).apply {
                    setImageResource(choice.preview)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    contentDescription = choice.label + "示例预览"
                },
                LinearLayout.LayoutParams(-1, dp(300)),
            )
            var tables: Spinner? = null
            if (!choice.agenda) {
                body.addView(text("绑定课表", 14f).apply { setPadding(0, dp(16), 0, dp(8)) })
                tables =
                    Spinner(this@WidgetConfigActivity).apply {
                        adapter =
                            ArrayAdapter(
                                this@WidgetConfigActivity,
                                android.R.layout.simple_spinner_dropdown_item,
                                data.tables.map { it.name },
                            )
                        setSelection(
                            data.tables
                                .indexOfFirst {
                                    it.id ==
                                        (data.settings["widget.$id.table"]?.toLongOrNull()
                                            ?: data.table.id)
                                }
                                .coerceAtLeast(0)
                        )
                    }
                body.addView(tables)
            } else body.addView(text("显示本机日程；右上角 + 直接添加日程。勾选后 10 秒移除，可在期间取消勾选。", 13f))
            val dark =
                com.google.android.material.checkbox
                    .MaterialCheckBox(this@WidgetConfigActivity)
                    .apply {
                        text = "深色背景"
                        isChecked = data.settings["widget.$id.dark"] == "true"
                    }
            if (choice.provider != WeekWidget::class.java) body.addView(dark)
            else body.addView(text("周课表同步所选课表的外观和时间，目标 3×3，支持双向拉伸；实际最小格数由桌面决定。", 13f))
            body.addView(
                button("添加组件") {
                    val tableChoice = tables?.selectedItemPosition?.let { data.tables[it].id }
                    val darkChoice = dark.isChecked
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
            )
            setContentView(
                ScrollView(this@WidgetConfigActivity).apply {
                    isFillViewport = true
                    addView(body)
                }
            )
        }
    }
}
