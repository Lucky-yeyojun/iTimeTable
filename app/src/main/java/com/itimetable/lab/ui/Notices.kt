package com.itimetable.lab.ui

import android.graphics.Color
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import com.google.android.material.snackbar.Snackbar

internal fun MainActivity.notice(
    message: String,
    actionLabel: String? = null,
    duration: Int = 2600,
    action: (() -> Unit)? = null,
) {
    val bar = Snackbar.make(glassScene, message, duration)
    if (actionLabel != null && action != null) bar.setAction(actionLabel) { action() }
    bar.animationMode = Snackbar.ANIMATION_MODE_FADE
    bar.setTextColor(if (darkTheme()) Color.WHITE else 0xff363a44.toInt())
    bar.setActionTextColor(IOS_ACCENT)
    bar.view.background =
        rounded(if (darkTheme()) 0xf0363943.toInt() else 0xfaeef0f6.toInt(), dp(16).toFloat())
    bar.view.elevation = dp(5).toFloat()
    bar.view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
        leftMargin = dp(20)
        rightMargin = dp(20)
        bottomMargin =
            dp(if (screen in listOf("schedule", "agenda", "import", "settings")) 94 else 24) +
                systemBarInsets.bottom
    }
    bar.show()
}
