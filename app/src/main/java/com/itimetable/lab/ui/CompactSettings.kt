package com.itimetable.lab.ui

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.*
import com.itimetable.lab.R
import com.itimetable.lab.domain.AgendaCompletionRules

internal fun MainActivity.choiceMenu(
    anchor: View,
    options: List<String>,
    selected: Int = -1,
    choose: (Int) -> Unit,
) {
    datePopover?.dismiss()
    val width = minOf(dp(272), resources.displayMetrics.widthPixels - dp(32))
    val panel: FrameLayout =
        if (glassEnabled()) surfacePanel(glassScene, 18)
        else
            FrameLayout(this).apply {
                background =
                    rounded(
                        if (darkTheme()) 0xf52b2d35.toInt() else 0xfaffffff.toInt(),
                        dp(18).toFloat(),
                    )
            }
    val body = column().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
    options.forEachIndexed { index, value ->
        if (index > 0)
            body.addView(
                View(this).apply {
                    setBackgroundColor(if (darkTheme()) 0x224f535e else 0x12676c78)
                },
                LinearLayout.LayoutParams(-1, 1).apply { setMargins(dp(10), 0, dp(10), 0) },
            )
        body.addView(
            row().apply {
                setPadding(dp(12), 0, dp(10), 0)
                contentDescription = "选择 $value"
                addView(
                    text(value, 14f, ink(0xff292c34.toInt())),
                    LinearLayout.LayoutParams(0, -2, 1f),
                )
                if (index == selected)
                    addView(
                        AgendaCheckView(this@choiceMenu).apply { completed = true },
                        LinearLayout.LayoutParams(dp(24), dp(30)),
                    )
                setOnClickListener {
                    datePopover?.dismiss()
                    choose(index)
                }
            },
            LinearLayout.LayoutParams(-1, dp(46)),
        )
    }
    panel.addView(
        InsetScrollView(this).apply {
            addView(body)
            isVerticalScrollBarEnabled = false
        }
    )
    val height =
        minOf(
            dp(12 + options.size * 46) + options.size - 1,
            resources.displayMetrics.heightPixels -
                systemBarInsets.top -
                systemBarInsets.bottom -
                dp(24),
        )
    val popup =
        PopupWindow(panel, width, height, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = dp(12).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
    datePopover = popup
    popup.setOnDismissListener { if (datePopover === popup) datePopover = null }
    val at = IntArray(2)
    anchor.getLocationOnScreen(at)
    val frame = android.graphics.Rect()
    window.decorView.getWindowVisibleDisplayFrame(frame)
    val safeTop = frame.top + dp(8)
    val safeBottom =
        frame.bottom -
            dp(if (screen in listOf("schedule", "agenda", "import", "settings")) 92 else 12)
    val below = at[1] + anchor.height + dp(4)
    val desiredY = if (below + height <= safeBottom) below else at[1] - height - dp(4)
    popup.showAtLocation(
        anchor.rootView,
        Gravity.TOP or Gravity.START,
        (at[0] + anchor.width - width).coerceIn(
            dp(12),
            (resources.displayMetrics.widthPixels - width - dp(12)).coerceAtLeast(dp(12)),
        ),
        desiredY.coerceIn(safeTop, (safeBottom - height).coerceAtLeast(safeTop)),
    )
    if (!glassScene.reducedMotion) {
        panel.pivotX = width.toFloat()
        panel.pivotY = 0f
        panel.scaleX = .94f
        panel.scaleY = .94f
        panel.alpha = 0f
        panel.translationY = -dp(5).toFloat()
        panel
            .animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .translationY(0f)
            .setDuration(260)
            .setInterpolator(OvershootInterpolator(.65f))
            .start()
    }
}

internal fun MainActivity.compactGroup(parent: LinearLayout): LinearLayout =
    column().apply {
        background = rounded(if (darkTheme()) 0xff25262d.toInt() else Color.WHITE, dp(18).toFloat())
        clipToOutline = true
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

internal fun MainActivity.compactOption(
    group: LinearLayout,
    title: String,
    value: String,
    choose: (View) -> Unit,
): LinearLayout {
    if (group.childCount > 0)
        group.addView(
            View(this).apply {
                setBackgroundColor(if (darkTheme()) 0xff3c3e47.toInt() else 0xffe7e8ec.toInt())
            },
            LinearLayout.LayoutParams(-1, 1).apply { setMargins(dp(14), 0, dp(14), 0) },
        )
    return row().apply {
        minimumHeight = dp(50)
        setPadding(dp(14), dp(6), dp(12), dp(6))
        addView(text(title, 15f, ink(0xff202128.toInt())), LinearLayout.LayoutParams(0, -2, 1f))
        addView(
            text(value, 13f, 0xff898c96.toInt()).apply {
                maxWidth = dp(170)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        )
        addView(
            ImageView(this@compactOption).apply {
                setImageResource(R.drawable.ic_choice_chevrons)
                imageTintList = android.content.res.ColorStateList.valueOf(ink(0xff77767f.toInt()))
            },
            LinearLayout.LayoutParams(dp(18), dp(20)).apply { marginStart = dp(5) },
        )
        setOnClickListener { choose(this) }
        group.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
}

internal fun MainActivity.showAgendaSettings() {
    val body = insetPage("日程设置")
    addAgendaManagement(body)
    addAgendaWidgetSettings(body)
}

internal fun MainActivity.addAgendaWidgetSettings(body: LinearLayout) {
    body.section("单日日程小组件")
    val show = com.itimetable.lab.domain.AgendaDayLayout.showCompleted(data.settings)
    compactOption(compactGroup(body), "显示已完成日程", if (show) "显示，移至底部" else "隐藏") { anchor ->
        choiceMenu(anchor, listOf("隐藏", "显示，移至底部"), if (show) 1 else 0) { index ->
            setOption(
                com.itimetable.lab.domain.AgendaDayLayout.SHOW_COMPLETED,
                (index == 1).toString(),
            )
        }
    }
}

internal fun MainActivity.addAgendaManagement(body: LinearLayout) {
    body.section("日程管理")
    val mode = AgendaCompletionRules.mode(data.settings)
    val modes = listOf("置灰并移至底部", "10 秒后自动删除")
    val durations = listOf("次日自动清理", "保留 7 天", "保留 30 天", "永久保留")
    val values = listOf(1, 7, 30, 0)
    val group = compactGroup(body)
    lateinit var retention: LinearLayout
    compactOption(group, "完成后处理", modes[if (mode == AgendaCompletionRules.AUTO) 1 else 0]) { anchor
        ->
        choiceMenu(anchor, modes, if (mode == AgendaCompletionRules.AUTO) 1 else 0) { index ->
            val show = index == 0
            if (show != (mode == AgendaCompletionRules.KEEP) && !glassScene.reducedMotion) {
                deferUiRefresh(280)
                val height = dp(50) + 1
                retention.visibility = View.VISIBLE
                ValueAnimator.ofInt(if (show) 0 else height, if (show) height else 0).apply {
                    duration = 240
                    addUpdateListener {
                        retention.layoutParams =
                            retention.layoutParams.apply { this.height = it.animatedValue as Int }
                    }
                    start()
                }
            }
            setOption(
                AgendaCompletionRules.MODE_KEY,
                if (show) AgendaCompletionRules.KEEP else AgendaCompletionRules.AUTO,
            )
        }
    }
    retention = column()
    compactOption(
        retention,
        "已完成保留时长",
        durations[values.indexOf(AgendaCompletionRules.retention(data.settings))],
    ) { anchor ->
        choiceMenu(
            anchor,
            durations,
            values.indexOf(AgendaCompletionRules.retention(data.settings)),
        ) { index ->
            setOption(AgendaCompletionRules.RETENTION_KEY, values[index].toString())
        }
    }
    // Keep the separator inside the animated row so no orphan line remains.
    retention.addView(
        View(this).apply {
            setBackgroundColor(if (darkTheme()) 0xff3c3e47.toInt() else 0xffe7e8ec.toInt())
        },
        0,
        LinearLayout.LayoutParams(-1, 1).apply { setMargins(dp(14), 0, dp(14), 0) },
    )
    group.addView(retention, LinearLayout.LayoutParams(-1, -2))
    retention.visibility = if (mode == AgendaCompletionRules.KEEP) View.VISIBLE else View.GONE
}
