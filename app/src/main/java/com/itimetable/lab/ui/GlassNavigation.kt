package com.itimetable.lab.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.*
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.itimetable.lab.R
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class GlassTab(
    val label: String,
    val description: String,
    val destination: String,
    val icon: Int,
)

internal val glassTabs =
    listOf(
        GlassTab("课表", "课表导航", "schedule", R.drawable.ic_twotone_class_24),
        GlassTab("导入", "导入课表", "import", R.drawable.ic_twotone_download_24),
        GlassTab("日程", "日程导航", "agenda", R.drawable.ic_twotone_event_note_24),
        GlassTab("设置", "全局设置导航", "settings", R.drawable.ic_outline_settings_24),
    )

internal fun MainActivity.glassEnabled() = data.settings["liquidGlass"] != "false"

internal fun MainActivity.openGlassTab(destination: String) {
    if (screen == destination) return
    history.clear()
    if (destination != "schedule") history.add("schedule")
    screen = destination
    render()
}

internal fun MainActivity.addGlassHeader(toolbar: MaterialToolbar) {
    toolbar.setBackgroundColor(Color.TRANSPARENT)
    val panel =
        GlassPanel(this, glassScene, 25).apply {
            addView(toolbar, FrameLayout.LayoutParams(-1, -1))
            onToneChanged = { dark ->
                val color = if (dark) 0xfff0f3ff.toInt() else 0xff25334c.toInt()
                toolbar.setTitleTextColor(color)
                toolbar.navigationIcon?.setTint(color)
            }
        }
    glassScene.chrome.addView(
        panel,
        FrameLayout.LayoutParams(-1, dp(50), Gravity.TOP).apply {
            setMargins(dp(24), dp(8), dp(24), 0)
        },
    )
}

internal fun MainActivity.showGlassScheduleHeader() {
    val panel = GlassPanel(this, glassScene, 29).apply { tag = "schedule_floating_header" }
    val row = row().apply { setPadding(dp(16), dp(4), dp(6), dp(4)) }
    val labels =
        column().apply {
            contentDescription = "选择周数"
            setOnClickListener { showWeekPicker() }
        }
    val date =
        text(
                scheduleDate().format(DateTimeFormatter.ofPattern("M月d日")),
                18f,
                0xff25334c.toInt(),
                true,
            )
            .apply {
                includeFontPadding = false
                tag = "schedule_header_date"
            }
    val subtitle =
        text("第 $selectedWeek 周  ·  ${scheduleDateStatus()}  ⌄", 10.5f, 0xff69768d.toInt()).apply {
            tag = "schedule_header_week"
            includeFontPadding = false
            setPadding(0, dp(3), 0, 0)
        }
    labels.addView(date)
    labels.addView(subtitle)
    row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
    val assistant = icon(R.drawable.ic_lucide_sparkles, "课表助手") { navigate("assistant") }.apply {
        background = null
        setPadding(dp(9), dp(11), dp(9), dp(11))
    }
    row.addView(assistant, LinearLayout.LayoutParams(dp(38), dp(44)))
    val share =
        icon(R.drawable.ic_outline_share1_24, "分享课表") {}
            .apply {
                background = null
                setOnClickListener { showExportMenu(this) }
            }
    val more =
        icon(R.drawable.ic_outline_more_vert_24, "更多") { showMore() }.apply { background = null }
    share.setPadding(dp(9), dp(11), dp(9), dp(11))
    more.setPadding(dp(9), dp(11), dp(9), dp(11))
    row.addView(share, LinearLayout.LayoutParams(dp(38), dp(44)))
    row.addView(more, LinearLayout.LayoutParams(dp(38), dp(44)))
    panel.addView(row, FrameLayout.LayoutParams(-1, -1))
    panel.onToneChanged = { dark ->
        val ink = if (dark) 0xfff0f3ff.toInt() else 0xff25334c.toInt()
        date.setTextColor(ink)
        subtitle.setTextColor(if (dark) 0xffc4cde1.toInt() else 0xff69768d.toInt())
        share.setColorFilter(ink)
        more.setColorFilter(ink)
        assistant.setColorFilter(ink)
    }
    share.setColorFilter(if (darkTheme()) Color.WHITE else 0xff25334c.toInt())
    more.setColorFilter(if (darkTheme()) Color.WHITE else 0xff25334c.toInt())
    glassScene.chrome.addView(
        panel,
        FrameLayout.LayoutParams(-1, dp(58), Gravity.TOP).apply {
            setMargins(dp(30), dp(8), dp(30), 0)
        },
    )
}

internal fun MainActivity.updateGlassDock() {
    val index = glassTabs.indexOfFirst { it.destination == screen }
    if (!glassEnabled() || index < 0) return
    val scene = glassScene
    if (scene.tabs == null) {
        scene.tabs = GlassTabBar(this)
        scene.dock.addView(
            scene.tabs,
            FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM).apply {
                setMargins(dp(16), 0, dp(84), dp(12))
            },
        )
        val add = GlassPanel(this, scene, 28)
        val button =
            icon(R.drawable.ic_outline_add_24, "添加课程") {
                scene.dock.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
                if (screen == "agenda") newAgenda() else newCourse()
            }
                .apply {
                    background = null
                    setPadding(dp(16), dp(16), dp(16), dp(16))
                    setColorFilter(if (darkTheme()) 0xffa9c4ff.toInt() else 0xff345dd5.toInt())
                }
        add.onToneChanged = { dark ->
            button.setColorFilter(if (dark) 0xffa9c4ff.toInt() else 0xff345dd5.toInt())
        }
        add.addView(button, FrameLayout.LayoutParams(-1, -1))
        scene.dock.addView(
            add,
            FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(16)
                bottomMargin = dp(12)
            },
        )
    }
    scene.tabs?.select(index, animate = scene.dock.visibility == View.VISIBLE || scene.frames > 1)
    (scene.dock.getChildAt(1) as? ViewGroup)?.getChildAt(0)?.contentDescription = if (screen == "agenda") "添加日程" else "添加课程"
    scene.dock.visibility = View.VISIBLE
}

/** A single material surface; its content uses ordinary readable controls. */
internal fun MainActivity.applyGlassSheet(
    sheet: BottomSheetDialog,
    body: View,
    cornerDp: Int = 32,
) {
    sheet.window?.let { window ->
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme()
            isAppearanceLightNavigationBars = !darkTheme()
        }
    }
    if (!glassEnabled()) {
        sheet.setContentView(body)
        return
    }
    val panel =
        GlassPanel(this, glassScene, cornerDp).apply {
            adaptsToBackdrop = false
            addView(body, FrameLayout.LayoutParams(-1, -2))
        }
    sheet.setContentView(panel)
    sheet.setOnShowListener {
        val container =
            sheet.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
        container?.setBackgroundColor(Color.TRANSPARENT)
        sheet.window?.setDimAmount(.16f)
    }
}

internal fun MainActivity.showGlassMenu(
    anchor: View,
    labels: List<String>,
    onSelect: (Int) -> Unit,
) {
    val panel = GlassPanel(this, glassScene, 26).apply { adaptsToBackdrop = false }
    val body = column().apply { setPadding(dp(7), dp(7), dp(7), dp(7)) }
    val popup =
        PopupWindow(panel, dp(246), -2, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            elevation = dp(12).toFloat()
        }
    labels.forEachIndexed { index, label ->
        body.addView(
            text(tr(label), 15f, 0xff202128.toInt()).apply {
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(50)
                setPadding(dp(17), dp(10), dp(17), dp(10))
                isFocusable = true
                setOnClickListener {
                    popup.dismiss()
                    onSelect(index)
                }
            },
            LinearLayout.LayoutParams(-1, -2),
        )
    }
    panel.addView(body, FrameLayout.LayoutParams(-1, -2))
    popup.showAsDropDown(anchor, 0, dp(8), Gravity.END)
}
