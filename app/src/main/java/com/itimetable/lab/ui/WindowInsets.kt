package com.itimetable.lab.ui

import android.graphics.Color
import android.os.Build
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** One content background extends behind both system bars; controls stay in the safe area. */
internal fun MainActivity.configureContinuousWindow() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.statusBarColor = Color.TRANSPARENT
    window.navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) {
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
    }
    glassScene.onSystemBarBackdrop = { top, bottom ->
        val controller = WindowCompat.getInsetsController(window, glassScene)
        val lightStatus = top > if (controller.isAppearanceLightStatusBars) .4f else .6f
        val lightNavigation = bottom > if (controller.isAppearanceLightNavigationBars) .4f else .6f
        if (controller.isAppearanceLightStatusBars != lightStatus)
            controller.isAppearanceLightStatusBars = lightStatus
        if (controller.isAppearanceLightNavigationBars != lightNavigation)
            controller.isAppearanceLightNavigationBars = lightNavigation
    }
    ViewCompat.setOnApplyWindowInsetsListener(glassScene) { _, windowInsets ->
        systemBarInsets =
            windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
        keyboardBottomInset = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        applyContentInsets(contentTopInsetDp)
        val safe = systemBarInsets
        glassScene.chrome.setPadding(safe.left, safe.top, safe.right, safe.bottom)
        glassScene.dock.setPadding(
            safe.left,
            safe.top,
            safe.right,
            maxOf(safe.bottom, keyboardBottomInset),
        )
        updateSettingsSearchInsets()
        // Relayout only: rebuilding the page here would discard a WebView or an editor draft.
        WindowInsetsCompat.CONSUMED
    }
    ViewCompat.requestApplyInsets(glassScene)
}

internal fun MainActivity.applyContentInsets(extraTopDp: Int = 0) {
    contentTopInsetDp = extraTopDp
    val safe = systemBarInsets
    root.setPadding(
        safe.left,
        safe.top + dp(extraTopDp),
        safe.right,
        maxOf(safe.bottom, keyboardBottomInset),
    )
}
