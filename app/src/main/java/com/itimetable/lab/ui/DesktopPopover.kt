package com.itimetable.lab.ui

import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import androidx.appcompat.app.AppCompatActivity

/**
 * Floating activities have a separate decor frame. Bound menus to the visible display instead.
 * https://developer.android.com/reference/android/widget/PopupWindow#setIsLaidOutInScreen(boolean)
 */
internal fun AppCompatActivity.showDesktopPopover(popup: PopupWindow, anchor: View) {
    val frame = Rect().also { window.decorView.getWindowVisibleDisplayFrame(it) }
    if (frame.width() <= 0 || frame.height() <= 0)
        frame.set(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
    val margin = dp(12)
    val width = minOf(popup.width, frame.width() - margin * 2).coerceAtLeast(dp(160))
    popup.contentView.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
    )
    popup.width = width
    popup.height = minOf(popup.contentView.measuredHeight, frame.height() - margin * 2)
    val position = IntArray(2).also { anchor.getLocationOnScreen(it) }
    val left =
        (position[0] + anchor.width - width).coerceIn(
            frame.left + margin,
            frame.right - width - margin,
        )
    val below = position[1] + anchor.height + dp(8)
    val above = position[1] - popup.height - dp(8)
    val top =
        when {
            below + popup.height <= frame.bottom - margin -> below
            above >= frame.top + margin -> above
            else -> frame.centerY() - popup.height / 2
        }.coerceIn(frame.top + margin, frame.bottom - popup.height - margin)
    if (Build.VERSION.SDK_INT >= 29) {
        popup.setIsLaidOutInScreen(true)
        popup.setIsClippedToScreen(true)
        popup.showAtLocation(window.decorView, Gravity.TOP or Gravity.LEFT, left, top)
    } else {
        // Earlier hosts place panels within the containing window; a centered panel avoids
        // clipping.
        popup.showAtLocation(window.decorView, Gravity.CENTER, 0, 0)
    }
}
