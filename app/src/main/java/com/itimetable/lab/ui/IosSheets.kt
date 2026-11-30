package com.itimetable.lab.ui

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

internal fun MainActivity.iosSheet(
    title: String,
    wheelContent: Boolean = false,
): Pair<BottomSheetDialog, LinearLayout> {
    val sheet = GuardedBottomSheetDialog(this)
    val body = column().apply { setPadding(dp(16), dp(8), dp(16), dp(16)) }
    body.addView(
        View(this).apply { background = rounded(0xffc7c8ce.toInt(), dp(2).toFloat()) },
        LinearLayout.LayoutParams(dp(32), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10)
        },
    )
    val header = FrameLayout(this)
    header.addView(
        text(title, 17f, 0xff202128.toInt(), true).apply { gravity = Gravity.CENTER },
        FrameLayout.LayoutParams(-1, -1),
    )
    header.addView(
        sheetCloseControl("关闭$title") { sheet.requestUserDismiss() },
        FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END or Gravity.CENTER_VERTICAL),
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
            setOnClickListener {
                actionTick()
                action()
            }
        },
        LinearLayout.LayoutParams(-1, owner.dp(48)).apply { topMargin = owner.dp(12) },
    )
}
