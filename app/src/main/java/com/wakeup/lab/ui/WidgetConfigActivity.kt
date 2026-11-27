package com.wakeup.lab.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wakeup.lab.LabApplication
import com.wakeup.lab.integration.SystemRefresh
import kotlinx.coroutines.launch

/** Standard Android widget-host configuration contract. */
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
        val repository = (application as LabApplication).repository
        lifecycleScope.launch {
            val data = repository.snapshot()
            val body =
                column().apply {
                    setPadding(dp(24), dp(32), dp(24), dp(24))
                    setBackgroundColor(pageColor())
                }
            body.addView(text(tr("桌面组件设置"), 22f))
            body.addView(text(tr("设置当前课表"), 14f).apply { setPadding(0, dp(24), 0, dp(8)) })
            val tables =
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
            val dark =
                com.google.android.material.checkbox
                    .MaterialCheckBox(this@WidgetConfigActivity)
                    .apply {
                        text = tr("深色背景")
                        isChecked = data.settings["widget.$id.dark"] == "true"
                    }
            body.addView(dark)
            body.addView(
                button("确定") {
                    lifecycleScope.launch {
                        repository.setting(
                            "widget.$id.table",
                            data.tables[tables.selectedItemPosition].id.toString(),
                        )
                        repository.setting("widget.$id.dark", dark.isChecked.toString())
                        SystemRefresh.update(this@WidgetConfigActivity)
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                        )
                        finish()
                    }
                }
            )
            setContentView(body)
        }
    }
}
