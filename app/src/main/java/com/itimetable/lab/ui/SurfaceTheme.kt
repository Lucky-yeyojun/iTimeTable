package com.itimetable.lab.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

internal data class SurfaceOptions(
    val enabled: Boolean = true,
    val opaque: Boolean = false,
    val reducedMotion: Boolean = false,
)

internal fun Context.surfaceActivity(): AppCompatActivity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is AppCompatActivity) return current
        val next = current.baseContext
        if (next === current) break
        current = next
    }
    return current as? AppCompatActivity
}

internal fun Context.surfaceOptions(): SurfaceOptions =
    when (val activity = surfaceActivity()) {
        is MainActivity ->
            SurfaceOptions(
                activity.glassEnabled(),
                activity.glassScene.reducedTransparency,
                activity.glassScene.reducedMotion,
            )
        is QuickAgendaActivity -> activity.surfaceOptions
        is WidgetConfigActivity -> activity.surfaceOptions
        else -> SurfaceOptions()
    }

internal fun Context.surfaceScene(): GlassScene? =
    when (val activity = surfaceActivity()) {
        is MainActivity -> activity.glassScene
        is QuickAgendaActivity -> activity.popupScene
        else -> null
    }

internal fun Context.surfacePanel(
    scene: GlassScene? = surfaceScene(),
    cornerDp: Int = 26,
): FrameLayout =
    if (scene != null && surfaceOptions().enabled)
        GlassPanel(this, scene, cornerDp).apply {
            adaptsToBackdrop = false
            frosted = true
            refractionStrength = 0f
            elevation = dp(6).toFloat()
            pressFeedbackEnabled = false
            tag = "glass_surface"
        }
    else
        FrameLayout(this).apply {
            background =
                rounded(
                    if (darkTheme()) 0xff262830.toInt() else 0xfffafafd.toInt(),
                    dp(cornerDp).toFloat(),
                )
        }

/** Public Android window blur where available; maintain contrast when the system disables it. */
internal fun Context.applyWindowSurface(
    window: Window,
    options: SurfaceOptions = surfaceOptions(),
    cornerDp: Int = 26,
) {
    tintWindowControls(window)
    val manager = getSystemService(WindowManager::class.java)
    fun update(available: Boolean) {
        val blur = options.enabled && !options.opaque && available
        window.setBackgroundDrawable(
            GradientDrawable().apply {
                cornerRadius = dp(cornerDp).toFloat()
                setColor(
                    if (darkTheme()) Color.argb(if (blur) 210 else 255, 28, 30, 40)
                    else Color.argb(if (blur) 218 else 255, 248, 249, 253)
                )
                if (options.enabled)
                    setStroke(
                        maxOf(1, (resources.displayMetrics.density * .5f).toInt()),
                        if (darkTheme()) 0x26ffffff else 0x99ffffff.toInt(),
                    )
            }
        )
        if (Build.VERSION.SDK_INT >= 31) window.setBackgroundBlurRadius(if (blur) dp(22) else 0)
    }
    update(Build.VERSION.SDK_INT >= 31 && manager.isCrossWindowBlurEnabled)
    if (Build.VERSION.SDK_INT >= 31) {
        val listener = java.util.function.Consumer<Boolean> { update(it) }
        manager.addCrossWindowBlurEnabledListener(listener)
        window.decorView.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}

                override fun onViewDetachedFromWindow(v: View) {
                    manager.removeCrossWindowBlurEnabledListener(listener)
                    v.removeOnAttachStateChangeListener(this)
                }
            }
        )
    }
}

internal fun Context.applyDialogSurface(dialog: AlertDialog) {
    val window = dialog.window ?: return
    tintWindowControls(window)
    window.setLayout(minOf(dp(340), resources.displayMetrics.widthPixels - dp(40)), -2)
    dialog.findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)?.apply {
        textSize = 18f
        setTextColor(ink(0xff202128.toInt()))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }
    val scene = surfaceScene()
    if (scene == null || !surfaceOptions().enabled) {
        applyWindowSurface(window)
        return
    }
    val body = dialog.findViewById<ViewGroup>(androidx.appcompat.R.id.parentPanel) ?: return
    if (body.parent is GlassPanel) return
    val parent = body.parent as? ViewGroup ?: return
    val index = parent.indexOfChild(body)
    val params = body.layoutParams
    parent.removeView(body)
    body.background = null
    val panel = surfacePanel(scene, 28)
    panel.addView(body, FrameLayout.LayoutParams(-1, -2))
    parent.addView(panel, index, params)
    dialog.listView?.setBackgroundColor(Color.TRANSPARENT)
    window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    window.setDimAmount(.18f)
    listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)
        .forEach { dialog.getButton(it)?.setTextColor(IOS_ACCENT) }
    scene.refreshBackdrop()
}

/** Fixed page chrome uses one material tone for its background and icon. */
internal fun MainActivity.pageBackControl(): View {
    val button =
        icon(com.itimetable.lab.R.drawable.ic_arrow_back_black_24, "返回") { back() }
            .apply { tag = "page_back" }
    if (!glassEnabled()) return button
    return GlassPanel(this, glassScene, 24).apply {
        adaptsToBackdrop = false
        button.background = null
        addView(button, FrameLayout.LayoutParams(-1, -1))
        onToneChanged = { dark ->
            button.imageTintList =
                android.content.res.ColorStateList.valueOf(
                    if (dark) 0xfff0f3ff.toInt() else 0xff25334c.toInt()
                )
        }
    }
}

internal fun Context.tintWindowControls(window: Window) {
    val activity = surfaceActivity()
    val source =
        if (activity is MainActivity && activity.window !== window)
            androidx.core.view.WindowCompat.getInsetsController(
                activity.window,
                activity.window.decorView,
            )
        else null
    androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = source?.isAppearanceLightStatusBars ?: !darkTheme()
        isAppearanceLightNavigationBars = source?.isAppearanceLightNavigationBars ?: !darkTheme()
    }
}
