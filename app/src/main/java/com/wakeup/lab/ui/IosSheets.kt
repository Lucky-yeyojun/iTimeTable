package com.wakeup.lab.ui

import android.os.Build
import android.view.*
import android.widget.*
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

internal fun View.selectionTick(frequent: Boolean = false) {
    performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 34 && frequent) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        else if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
        else HapticFeedbackConstants.CLOCK_TICK
    )
}

internal fun MainActivity.iosSheet(title: String, wheelContent: Boolean = false): Pair<BottomSheetDialog, LinearLayout> {
    val sheet = BottomSheetDialog(this)
    val body = column().apply { setPadding(dp(18), dp(10), dp(18), dp(22)) }
    body.addView(
        View(this).apply { background = rounded(0xffc7c8ce.toInt(), dp(2).toFloat()) },
        LinearLayout.LayoutParams(dp(32), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        },
    )
    val header = FrameLayout(this)
    header.addView(
        text(title, 18f, 0xff202128.toInt(), true).apply { gravity = Gravity.CENTER },
        FrameLayout.LayoutParams(-1, -1),
    )
    header.addView(
        text("×", 25f, 0xff77767f.toInt()).apply {
            gravity = Gravity.CENTER
            contentDescription = "关闭$title"
            background =
                rounded(
                    if (darkTheme()) 0xff3b3d47.toInt() else 0xffeeeef2.toInt(),
                    dp(18).toFloat(),
                )
            setOnClickListener { sheet.dismiss() }
        },
        FrameLayout.LayoutParams(dp(36), dp(36), Gravity.END or Gravity.CENTER_VERTICAL),
    )
    body.addView(header, LinearLayout.LayoutParams(-1, dp(48)))
    applyGlassSheet(sheet, body, if (title == "显示主题") 24 else 32)
    if (wheelContent) (body.parent as? GlassPanel)?.pressFeedbackEnabled = false
    return sheet to body
}

internal fun BottomSheetDialog.present() {
    show()
    behavior.state = BottomSheetBehavior.STATE_EXPANDED
    window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
}

internal fun LinearLayout.sheetSave(owner: MainActivity, action: () -> Unit) {
    addView(
        owner.text("保存", 16f, android.graphics.Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(IOS_ACCENT, owner.dp(24).toFloat())
            setOnClickListener { action() }
        },
        LinearLayout.LayoutParams(-1, owner.dp(48)).apply { topMargin = owner.dp(18) },
    )
}
