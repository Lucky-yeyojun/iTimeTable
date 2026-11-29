package com.itimetable.lab.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

private class PhonePreview(context: Context, val dark: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val save = canvas.save()
        canvas.scale(width / 112f, height / 190f)
        paint.color = if (dark) 0xff17191f.toInt() else Color.WHITE
        canvas.drawRoundRect(2f, 2f, 110f, 188f, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (dark) 0xff4a4d57.toInt() else 0xffe6e7ec.toInt()
        canvas.drawRoundRect(2f, 2f, 110f, 188f, 14f, 14f, paint)
        paint.style = Paint.Style.FILL
        paint.color = if (dark) Color.WHITE else 0xff202128.toInt()
        paint.textSize = 5f
        canvas.drawText("9:16", 10f, 13f, paint)
        paint.textSize = 9f
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        canvas.drawText("课表", 10f, 35f, paint)
        paint.typeface = Typeface.DEFAULT
        val colors =
            intArrayOf(
                0xfff3b97e.toInt(),
                0xff8cd9aa.toInt(),
                0xff82cce5.toInt(),
                0xffe6a0d3.toInt(),
                0xffb5a3e8.toInt(),
            )
        for (col in 0..4) for (row in 0..3) {
            if ((col + row) % 4 == 1) continue
            paint.color = colors[(col + row) % colors.size]
            val x = 10 + col * 18f
            val y = 51 + row * 27f
            canvas.drawRoundRect(x, y, x + 15, y + 23, 3f, 3f, paint)
        }
        paint.color = if (dark) 0xff333640.toInt() else 0xfff1f2f6.toInt()
        canvas.drawRoundRect(9f, 166f, 103f, 180f, 7f, 7f, paint)
        paint.color = IOS_ACCENT
        canvas.drawCircle(93f, 173f, 7f, paint)
        canvas.restoreToCount(save)
    }
}

internal fun MainActivity.showThemePicker() {
    if (themeSheet?.isShowing == true) {
        themeRefresh?.invoke()
        return
    }
    themePickerOpen = true
    val (sheet, body) = iosSheet("显示主题")
    (sheet as? GuardedBottomSheetDialog)?.trackInputChanges=false // Changes here are applied immediately.
    themeSheet = sheet
    val previews = row().apply { gravity = Gravity.CENTER }
    val frames = mutableListOf<LinearLayout>()
    val checks = mutableListOf<TextView>()
    listOf(false, true).forEachIndexed { index, dark ->
        val card =
            column().apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = if (dark) "深色预览" else "浅色预览"
                isFocusable = true
                setOnClickListener { setOption("theme", if (dark) "深色" else "浅色") }
            }
        card.addView(PhonePreview(this, dark), LinearLayout.LayoutParams(dp(101), dp(172)))
        card.addView(
            text(if (dark) "深色" else "浅色", 15f, 0xff202128.toInt()).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(10), 0, dp(5))
            }
        )
        val check =
            text("○", 22f, 0xffb1b4bd.toInt()).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        card.addView(check, LinearLayout.LayoutParams(dp(26), dp(26)))
        frames.add(card)
        checks.add(check)
        previews.addView(
            card,
            LinearLayout.LayoutParams(0, -2, 1f).apply {
                leftMargin = dp(if (index == 0) 0 else 12)
            },
        )
    }
    body.addView(
        previews,
        LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(14)
            bottomMargin = dp(16)
        },
    )
    val toggle =
        IosToggle(this).apply {
            contentDescription = "跟随系统"
            onCheckedChange = { follow ->
                setOption("theme", if (follow) "跟随系统" else if (darkTheme()) "深色" else "浅色")
            }
        }
    val followRow =
        body.setting("跟随系统").apply {
            setPadding(dp(16), dp(4), dp(12), dp(4))
            setOnClickListener { toggle.performClick() }
        }
    followRow.addView(toggle, LinearLayout.LayoutParams(dp(58), dp(48)))
    themeRefresh = {
        val choice = data.settings["theme"] ?: "跟随系统"
        val following = choice == "跟随系统" || choice.isBlank()
        val systemDark =
            Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        val selected = if (if (following) systemDark else choice == "深色") 1 else 0
        toggle.setChecked(following)
        frames.forEachIndexed { index, card ->
            val active = index == selected
            card.isSelected = active
            card.background =
                GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat()
                    setColor(if (active) 0x0fff2d65 else Color.TRANSPARENT)
                    setStroke(dp(2), if (active) IOS_ACCENT else Color.TRANSPARENT)
                }
            checks[index].text = if (active) "✓" else ""
            checks[index].setTextColor(if (active) Color.WHITE else 0xffb1b4bd.toInt())
            checks[index].textSize = if (active) 17f else 22f
            checks[index].includeFontPadding = false
            checks[index].background =
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (active) IOS_ACCENT else Color.TRANSPARENT)
                    if (!active) setStroke(dp(1), 0xffb1b4bd.toInt())
                }
        }
    }
    themeRefresh?.invoke()
    sheet.setOnDismissListener {
        themePickerOpen = false
        themeSheet = null
        themeRefresh = null
    }
    sheet.present()
}
