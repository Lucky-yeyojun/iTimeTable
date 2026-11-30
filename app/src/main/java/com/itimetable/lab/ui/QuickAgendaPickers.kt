package com.itimetable.lab.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.time.LocalDate
import java.time.LocalTime

/** Anchored controls keep the desktop form visible and apply wheel values only on confirmation. */
internal class QuickAgendaPickers(private val owner: AppCompatActivity) {
    private var popup: PopupWindow? = null

    fun dismiss(): Boolean {
        val wasShowing = popup?.isShowing == true
        popup?.dismiss()
        popup = null
        return wasShowing
    }

    private fun prepare() {
        dismiss()
        owner
            .getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            .hideSoftInputFromWindow(owner.window.decorView.windowToken, 0)
    }

    fun date(anchor: View, value: LocalDate, chosen: (LocalDate) -> Unit) {
        prepare()
        popup =
            owner.calendarPopover(anchor, value, action = chosen).also { window ->
                window.setOnDismissListener { if (popup === window) popup = null }
            }
    }

    fun time(anchor: View, name: String, value: String, chosen: (String) -> Unit) =
        with(owner) {
            prepare()
            val initial = LocalTime.parse(value)
            val body =
                column().apply {
                    setPadding(dp(16), dp(10), dp(16), dp(14))
                    background =
                        rounded(
                            if (darkTheme()) 0xff262830.toInt() else 0xfffafafd.toInt(),
                            dp(24).toFloat(),
                        )
                }
            body.addView(
                text(name, 16f, ink(0xff202128.toInt()), true).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(-1, dp(40)),
            )
            val hour = IosWheel(this, "小时", 0, 23, initial.hour) { "%02d".format(it) }
            val minute = IosWheel(this, "分钟", 0, 59, initial.minute) { "%02d".format(it) }
            body.addView(
                row().apply {
                    addView(hour, LinearLayout.LayoutParams(0, dp(196), 1f))
                    addView(
                        text(":", 22f).apply { gravity = Gravity.CENTER },
                        LinearLayout.LayoutParams(dp(24), dp(196)),
                    )
                    addView(minute, LinearLayout.LayoutParams(0, dp(196), 1f))
                }
            )
            val window =
                PopupWindow(
                        body,
                        minOf(dp(304), resources.displayMetrics.widthPixels - dp(48)),
                        -2,
                        true,
                    )
                    .apply {
                        isOutsideTouchable = true
                        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                        elevation = dp(12).toFloat()
                        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
                        setOnDismissListener { if (popup === this) popup = null }
                    }
            val actions = row()
            actions.addView(
                text("取消", 15f, IOS_ACCENT).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "取消时间选择"
                    setOnClickListener { window.dismiss() }
                },
                LinearLayout.LayoutParams(0, dp(44), 1f),
            )
            actions.addView(
                text("完成", 15f, IOS_ACCENT, true).apply {
                    gravity = Gravity.CENTER
                    background =
                        rounded(
                            if (darkTheme()) 0xff49313c.toInt() else 0xffffe6ee.toInt(),
                            dp(18).toFloat(),
                        )
                    contentDescription = "完成时间选择"
                    setOnClickListener {
                        val selected = LocalTime.of(hour.value, minute.value).toString()
                        window.dismiss()
                        chosen(selected)
                    }
                },
                LinearLayout.LayoutParams(0, dp(44), 1f),
            )
            body.addView(actions)
            localizeTree(body)
            popup = window
            showDesktopPopover(window, anchor)
        }
}
