package com.itimetable.lab.ui

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import java.util.WeakHashMap

private val feedbackAt = WeakHashMap<View, Long>()

/** Discrete actions only. Native View feedback respects the user's system haptic setting. */
internal fun View.actionTick() {
    val now = SystemClock.uptimeMillis()
    val previous = feedbackAt[this]
    if (previous != null && now - previous < 90) return
    feedbackAt[this] = now
    performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.CONTEXT_CLICK
    )
}
