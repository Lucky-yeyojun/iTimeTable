package com.itimetable.lab.ui

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal fun MainActivity.datePill(
    selected: LocalDate,
    description: String,
    chosen: (LocalDate) -> Unit,
): TextView =
    text(selected.format(DateTimeFormatter.ofPattern("yyyy年M月d日")), 14f, IOS_ACCENT).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background =
            rounded(if (darkTheme()) 0xff3d3e47.toInt() else 0xfff0f0f4.toInt(), dp(18).toFloat())
        contentDescription = description
        setOnClickListener { showDatePopover(this, selected, chosen) }
    }

internal fun LinearLayout.dateSetting(
    title: String,
    selected: LocalDate,
    action: (LocalDate) -> Unit,
) {
    val owner = context as MainActivity
    val row = setting(title)
    val pill = owner.datePill(selected, "$title 日期选择", action)
    row.addView(pill)
    row.setOnClickListener { pill.performClick() }
}

internal fun MainActivity.showDatePopover(
    anchor: View,
    selected: LocalDate,
    action: (LocalDate) -> Unit,
) {
    datePopover?.dismiss()
    val popup = calendarPopover(anchor, selected, glassScene, action)
    datePopover = popup
    popup.setOnDismissListener { if (datePopover === popup) datePopover = null }
}

/** The same compact calendar can be hosted by a page or a standalone desktop editor. */
internal fun AppCompatActivity.calendarPopover(
    anchor: View,
    selected: LocalDate,
    scene: GlassScene? = null,
    action: (LocalDate) -> Unit,
): PopupWindow {
    val root = window.decorView
    val frame = Rect().also { root.getWindowVisibleDisplayFrame(it) }
    val width =
        minOf(dp(350), (root.width.takeIf { it > 0 } ?: frame.width()) - dp(24))
            .coerceAtLeast(dp(230))
    var month = YearMonth.from(selected)
    var choosingMonth = false
    val panel: FrameLayout =
        if (scene != null)
            GlassPanel(this, scene, 28).apply {
                adaptsToBackdrop = false
                pressFeedbackEnabled = false
            }
        else FrameLayout(this)
    val body =
        column().apply {
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background =
                rounded(
                    if (scene == null) (if (darkTheme()) 0xff262730.toInt() else 0xfffafafd.toInt())
                    else (if (darkTheme()) 0xf5262730.toInt() else 0xfafafafd.toInt()),
                    dp(28).toFloat(),
                )
        }
    val scroll =
        InsetScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
    panel.addView(scroll, FrameLayout.LayoutParams(-1, -2))
    val popup =
        PopupWindow(panel, width, -2, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dp(18).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
    fun resize() {
        body.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        popup.height = minOf(body.measuredHeight, (frame.height() - dp(24)).coerceAtLeast(dp(160)))
        if (popup.isShowing) popup.update(width, popup.height)
    }
    lateinit var draw: () -> Unit
    draw = {
        body.removeAllViews()
        val header = row()
        val monthLabel =
            if (resources.configuration.fontScale > 1.4f) "${month.year}/${month.monthValue}"
            else "${month.year}年${month.monthValue}月"
        header.addView(
            text(monthLabel, 18f, if (choosingMonth) IOS_ACCENT else ink(0xff202128.toInt()), true)
                .apply {
                    gravity = Gravity.CENTER_VERTICAL
                    maxLines = 1
                    contentDescription = "切换年月"
                    setOnClickListener {
                        choosingMonth = !choosingMonth
                        draw()
                    }
                },
            LinearLayout.LayoutParams(0, dp(46), 1f),
        )
        header.addView(
            text(if (choosingMonth) "⌄" else "›", 25f, IOS_ACCENT, true).apply {
                gravity = Gravity.CENTER
                setOnClickListener {
                    choosingMonth = !choosingMonth
                    draw()
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(24), dp(44)),
        )
        for (delta in listOf(-1L, 1L)) header.addView(
            text(if (delta < 0) "‹" else "›", 32f, IOS_ACCENT).apply {
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 32f)
                gravity = Gravity.CENTER
                contentDescription = if (delta < 0) "上个月" else "下个月"
                isEnabled =
                    !choosingMonth &&
                        (if (delta < 0) month > YearMonth.of(1900, 1)
                        else month < YearMonth.of(2200, 12))
                alpha = if (isEnabled) 1f else .25f
                setOnClickListener {
                    month = month.plusMonths(delta)
                    selectionTick()
                    draw()
                }
            },
            LinearLayout.LayoutParams(dp(40), dp(44)),
        )
        body.addView(header)
        if (choosingMonth) {
            val years = IosWheel(this, "选择年份", 1900, 2200, month.year) { "${it}年" }
            val months = IosWheel(this, "选择月份", 1, 12, month.monthValue) { "${it}月" }
            body.addView(
                row().apply {
                    addView(years, LinearLayout.LayoutParams(0, dp(228), 1.25f))
                    addView(months, LinearLayout.LayoutParams(0, dp(228), 1f))
                }
            )
            body.addView(
                text("完成", 15f, IOS_ACCENT, true).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "完成年月选择"
                    background =
                        rounded(
                            if (darkTheme()) 0xff39303e.toInt() else 0xffffe9ef.toInt(),
                            dp(20).toFloat(),
                        )
                    setOnClickListener {
                        month = YearMonth.of(years.value, months.value)
                        choosingMonth = false
                        draw()
                    }
                },
                LinearLayout.LayoutParams(-1, dp(42)),
            )
        } else {
            val weekdays = row()
            listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日").forEach {
                weekdays.addView(
                    text(it, 10.5f, 0xff9699a2.toInt()).apply { gravity = Gravity.CENTER },
                    LinearLayout.LayoutParams(0, dp(30), 1f),
                )
            }
            body.addView(weekdays)
            val offset = month.atDay(1).dayOfWeek.value - 1
            for (r in 0..5) {
                val week = row()
                for (c in 0..6) {
                    val day = r * 7 + c - offset + 1
                    val cell = FrameLayout(this)
                    if (day in 1..month.lengthOfMonth()) {
                        val date = month.atDay(day)
                        val chosen = date == selected
                        cell.isSelected = chosen
                        cell.contentDescription = "选择日期 $date"
                        cell.isFocusable = true
                        cell.addView(
                            text(
                                    day.toString(),
                                    17f,
                                    if (chosen || date == LocalDate.now()) IOS_ACCENT
                                    else ink(0xff202128.toInt()),
                                    chosen,
                                )
                                .apply {
                                    gravity = Gravity.CENTER
                                    includeFontPadding = false
                                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                    if (chosen)
                                        background =
                                            GradientDrawable().apply {
                                                shape = GradientDrawable.OVAL
                                                setColor(
                                                    if (darkTheme()) 0xff633143.toInt()
                                                    else 0xffffe4ec.toInt()
                                                )
                                            }
                                },
                            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER),
                        )
                        cell.setOnClickListener {
                            cell.selectionTick()
                            popup.dismiss()
                            action(date)
                        }
                    }
                    week.addView(cell, LinearLayout.LayoutParams(0, dp(42), 1f))
                }
                body.addView(week)
            }
        }
        localizeTree(body)
        resize()
    }
    draw()
    if (scene == null) {
        showDesktopPopover(popup, anchor)
        return popup
    }
    val position = IntArray(2)
    anchor.getLocationOnScreen(position)
    val available = frame.bottom - position[1] - anchor.height
    var parent = anchor.parent
    while (parent != null && parent !is ScrollView) parent = parent.parent
    if (popup.height + dp(10) > available && parent is ScrollView)
        parent.scrollBy(
            0,
            minOf(
                popup.height + dp(10) - available,
                (position[1] - frame.top - dp(68)).coerceAtLeast(0),
            ),
        )
    anchor.getLocationOnScreen(position)
    val minimumLeft = frame.left + dp(12)
    val maximumLeft = (frame.right - width - dp(12)).coerceAtLeast(minimumLeft)
    val left = (position[0] + anchor.width - width).coerceIn(minimumLeft, maximumLeft)
    popup.showAsDropDown(anchor, left - position[0], dp(8), Gravity.LEFT)
    return popup
}
