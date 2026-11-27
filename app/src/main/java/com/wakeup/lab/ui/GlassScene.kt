package com.wakeup.lab.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.WeakHashMap

/** Records only the content layer. Glass and its labels are never sampled into themselves. */
internal class GlassScene(context: Context, val content: LinearLayout) : FrameLayout(context) {
    val chrome = FrameLayout(context)
    val dock = FrameLayout(context)
    private val sampler = Bitmap.createBitmap(48, 80, Bitmap.Config.ARGB_8888)
    private val sampleCanvas = Canvas(sampler)
    private var sampledAt = -1000L
    private val panels = WeakHashMap<GlassPanel, Boolean>()
    private val sourcePosition = IntArray(2)
    private val panelPosition = IntArray(2)
    private val renderer: GlassRenderer? =
        if (Build.VERSION.SDK_INT >= 33) runCatching { AgslGlassRenderer() }.getOrNull() else null
    var effectsEnabled = true
    var reducedTransparency = false
    var reducedMotion = false
    var frames = 0L
        private set

    val rendererName
        get() = renderer?.name ?: "translucent-fallback"

    var tabs: GlassTabBar? = null
    var onSystemBarBackdrop: ((Float, Float) -> Unit)? = null

    fun register(panel: GlassPanel) {
        panels[panel] = true
    }

    init {
        clipChildren = false
        clipToPadding = false
        addView(content, LayoutParams(-1, -1))
        addView(chrome, LayoutParams(-1, -1))
        addView(dock, LayoutParams(-1, -1))
        chrome.clipChildren = false
        dock.clipChildren = false
    }

    fun configure(enabled: Boolean, transparency: Boolean, motion: Boolean) {
        effectsEnabled = enabled
        reducedTransparency = transparency
        reducedMotion =
            motion ||
                (Build.VERSION.SDK_INT >= 26 &&
                    !android.animation.ValueAnimator.areAnimatorsEnabled())
        chrome.removeAllViews()
        dock.visibility = View.GONE
        sampledAt = -1000L
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (content.width > 0 && content.height > 0) {
            if (effectsEnabled && canvas.isHardwareAccelerated) renderer?.record(content)
            // A tiny, infrequent CPU sample is for contrast only. The optical backdrop stays on
            // GPU.
            val now = SystemClock.uptimeMillis()
            if (now - sampledAt >= 240L) {
                sampler.eraseColor(context.pageColor())
                sampleCanvas.save()
                sampleCanvas.scale(48f / content.width, 80f / content.height)
                content.draw(sampleCanvas)
                sampleCanvas.restore()
                sampledAt = now
                onSystemBarBackdrop?.invoke(stripLuminance(1), stripLuminance(78))
                // Child display lists otherwise keep stale contrast after the content changes.
                panels.keys.toList().forEach { if (it.isAttachedToWindow) it.invalidate() }
            }
            frames++
        }
        super.dispatchDraw(canvas)
    }

    private fun stripLuminance(y: Int): Float {
        var light = 0f
        for (x in 4..44 step 8) {
            val color = sampler.getPixel(x, y)
            light +=
                (Color.red(color) * .2126f +
                    Color.green(color) * .7152f +
                    Color.blue(color) * .0722f) / 255f
        }
        return light / 6f
    }

    fun drawBackdrop(panel: GlassPanel, canvas: Canvas): Boolean {
        if (renderer == null || !canvas.isHardwareAccelerated) return false
        content.getLocationOnScreen(sourcePosition)
        panel.getLocationOnScreen(panelPosition)
        return renderer.draw(
            canvas,
            panel,
            (panelPosition[0] - sourcePosition[0]).toFloat(),
            (panelPosition[1] - sourcePosition[1]).toFloat(),
            reducedTransparency,
        )
    }

    fun luminance(panel: View): Float {
        if (content.width == 0 || content.height == 0) return if (context.darkTheme()) .1f else .9f
        content.getLocationOnScreen(sourcePosition)
        panel.getLocationOnScreen(panelPosition)
        val cx = (panelPosition[0] - sourcePosition[0] + panel.width / 2f) / content.width * 48
        val cy = (panelPosition[1] - sourcePosition[1] + panel.height / 2f) / content.height * 80
        var result = 0f
        for (dy in -1..1) for (dx in -1..1) {
            val color =
                sampler.getPixel(
                    (cx.toInt() + dx * 4).coerceIn(0, 47),
                    (cy.toInt() + dy).coerceIn(0, 79),
                )
            result +=
                (Color.red(color) * .2126f +
                    Color.green(color) * .7152f +
                    Color.blue(color) * .0722f) / 255f
        }
        return result / 9
    }

    override fun onDetachedFromWindow() {
        renderer?.release()
        super.onDetachedFromWindow()
    }
}

internal interface GlassRenderer {
    val name: String

    fun record(content: View)

    fun draw(
        canvas: Canvas,
        panel: GlassPanel,
        x: Float,
        y: Float,
        reducedTransparency: Boolean,
    ): Boolean

    fun release()
}
