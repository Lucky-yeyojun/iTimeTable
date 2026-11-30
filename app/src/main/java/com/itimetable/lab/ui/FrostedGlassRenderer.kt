package com.itimetable.lab.ui

import android.graphics.*
import android.view.View
import androidx.annotation.RequiresApi
import java.util.WeakHashMap

/** Android 12 backdrop blur. Blurs the recorded content, never the icons or text. */
@RequiresApi(31)
internal class FrostedGlassRenderer : GlassRenderer {
    override val name = "rendernode-blur"
    private val source = RenderNode("iTimeTable backdrop")
    private val layers = WeakHashMap<GlassPanel, RenderNode>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blur: RenderEffect? = null
    private var softBlur: RenderEffect? = null

    override fun record(content: View, drawContent: (Canvas) -> Unit) {
        source.setPosition(0, 0, content.width, content.height)
        val recording = source.beginRecording()
        try {
            drawContent(recording)
        } finally {
            source.endRecording()
        }
    }

    override fun draw(
        canvas: Canvas,
        panel: GlassPanel,
        x: Float,
        y: Float,
        reducedTransparency: Boolean,
    ): Boolean {
        if (!source.hasDisplayList()) return false
        val node = layers.getOrPut(panel) { RenderNode("iTimeTable frosted surface") }
        node.setPosition(0, 0, panel.width, panel.height)
        val recording = node.beginRecording()
        if (panel.frosted)
            recording.drawColor(if (panel.isDark) 0xff1c1e28.toInt() else 0xfffafbfd.toInt())
        recording.translate(-x, -y)
        recording.drawRenderNode(source)
        node.endRecording()
        if (blur == null)
            blur =
                RenderEffect.createBlurEffect(
                    panel.resources.displayMetrics.density * 8,
                    panel.resources.displayMetrics.density * 8,
                    Shader.TileMode.CLAMP,
                )
        if (panel.frosted && softBlur == null)
            softBlur =
                RenderEffect.createBlurEffect(
                    panel.resources.displayMetrics.density * 16,
                    panel.resources.displayMetrics.density * 16,
                    Shader.TileMode.CLAMP,
                )
        node.setRenderEffect(if (panel.frosted) softBlur else blur)
        canvas.drawRenderNode(node)
        paint.color =
            if (panel.isDark)
                Color.argb(
                    if (reducedTransparency) 250 else if (panel.frosted) 225 else 100,
                    24,
                    28,
                    39,
                )
            else
                Color.argb(
                    if (reducedTransparency) 250 else if (panel.frosted) 215 else 100,
                    250,
                    252,
                    255,
                )
        canvas.drawRoundRect(
            0f,
            0f,
            panel.width.toFloat(),
            panel.height.toFloat(),
            panel.radius,
            panel.radius,
            paint,
        )
        return true
    }

    override fun release() {
        layers.values.forEach { it.discardDisplayList() }
        layers.clear()
        source.discardDisplayList()
    }
}
