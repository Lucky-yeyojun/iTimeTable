package com.itimetable.lab.ui

import android.graphics.*
import android.view.View
import androidx.annotation.RequiresApi
import java.util.WeakHashMap

/** Shared GPU backdrop for View surfaces and the Compose navigation lens. */
@RequiresApi(33)
internal class AgslGlassRenderer : GlassRenderer {
    override val name = "agsl-refraction"
    private val scene = RenderNode("iTimeTable content backdrop")

    private class Layer {
        val node = RenderNode("iTimeTable liquid glass")
        val shader = RuntimeShader(SOURCE)
        var blurRadius = -1f
        var blur: RenderEffect? = null
    }

    private val frostPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val layers = WeakHashMap<GlassPanel, Layer>()
    private val lenses = WeakHashMap<GlassPanel, Layer>()

    override fun record(content: View, drawContent: (Canvas) -> Unit) {
        scene.setPosition(0, 0, content.width, content.height)
        val canvas = scene.beginRecording()
        try {
            drawContent(canvas)
        } finally {
            scene.endRecording()
        }
    }

    override fun draw(
        canvas: Canvas,
        panel: GlassPanel,
        x: Float,
        y: Float,
        reducedTransparency: Boolean,
    ): Boolean {
        if (!scene.hasDisplayList() || panel.width <= 0 || panel.height <= 0) return false
        val layer = layers.getOrPut(panel) { Layer() }
        val w = panel.width
        val h = panel.height
        val d = panel.resources.displayMetrics.density
        val substantial = h > d * 130f
        layer.node.setPosition(0, 0, w, h)
        val recording = layer.node.beginRecording()
        try {
            // Fill uncovered areas before sampling a smaller floating editor window.
            if (panel.frosted)
                recording.drawColor(if (panel.isDark) 0xff1c1e28.toInt() else 0xfffafbfd.toInt())
            recording.translate(-x, -y)
            recording.drawRenderNode(scene)
        } finally {
            layer.node.endRecording()
        }
        if (panel.frosted) {
            val radius = d * 16f
            if (layer.blurRadius != radius) {
                layer.blurRadius = radius
                layer.blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            }
            layer.node.setRenderEffect(layer.blur)
            canvas.drawRenderNode(layer.node)
            frostPaint.color =
                if (panel.isDark) Color.argb(if (reducedTransparency) 250 else 225, 28, 30, 40)
                else Color.argb(if (reducedTransparency) 250 else 215, 250, 251, 253)
            canvas.drawRoundRect(
                0f,
                0f,
                w.toFloat(),
                h.toFloat(),
                panel.radius,
                panel.radius,
                frostPaint,
            )
            return true
        }
        layer.shader.apply {
            setFloatUniform("size", w.toFloat(), h.toFloat())
            setFloatUniform("radius", panel.radius)
            setFloatUniform("density", d)
            setFloatUniform("dark", if (panel.isDark) 1f else 0f)
            setFloatUniform(
                "opaque",
                if (reducedTransparency) 1f else if (substantial) .24f else 0f,
            )
            setFloatUniform("press", panel.press)
            setFloatUniform("light", panel.lightX, panel.lightY)
            setFloatUniform("bend", panel.refractionStrength)
            setFloatUniform("droplet", 0f)
        }
        // Rebind after changing uniforms: RenderEffect snapshots the shader state.
        val radius = d * if (reducedTransparency || substantial) 10f else 3.2f
        if (layer.blurRadius != radius) {
            layer.blurRadius = radius
            layer.blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        }
        layer.node.setRenderEffect(
            RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(layer.shader, "backdrop"),
                layer.blur!!,
            )
        )
        canvas.drawRenderNode(layer.node)
        return true
    }

    override fun release() {
        layers.values.forEach { it.node.discardDisplayList() }
        layers.clear()
        lenses.values.forEach { it.node.discardDisplayList() }
        lenses.clear()
        scene.discardDisplayList()
    }

    override fun drawLens(
        canvas: Canvas,
        panel: GlassPanel,
        bounds: RectF,
        x: Float,
        y: Float,
        velocity: Float,
    ): Boolean {
        if (!scene.hasDisplayList()) return false
        val layer = lenses.getOrPut(panel) { Layer() }
        val w = kotlin.math.ceil(bounds.width()).toInt()
        val h = kotlin.math.ceil(bounds.height()).toInt()
        val d = panel.resources.displayMetrics.density
        layer.node.setPosition(0, 0, w, h)
        val recording = layer.node.beginRecording()
        recording.translate(-x - bounds.left, -y - bounds.top)
        recording.drawRenderNode(scene)
        layer.node.endRecording()
        layer.shader.apply {
            setFloatUniform("size", w.toFloat(), h.toFloat())
            setFloatUniform("radius", h / 2f)
            setFloatUniform("density", d)
            setFloatUniform("dark", if (panel.isDark) 1f else 0f)
            setFloatUniform("opaque", 0f)
            setFloatUniform("press", 0f)
            setFloatUniform("light", -.65f + velocity.coerceIn(-10f, 10f) * .025f, -.85f)
            setFloatUniform("bend", 1f)
            setFloatUniform("droplet", 1f)
        }
        layer.node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(layer.shader, "backdrop"))
        val save = canvas.save()
        canvas.clipPath(
            Path().apply {
                addRoundRect(bounds, bounds.height() / 2, bounds.height() / 2, Path.Direction.CW)
            }
        )
        canvas.translate(bounds.left, bounds.top)
        canvas.drawRenderNode(layer.node)
        canvas.restoreToCount(save)
        return true
    }

    companion object {
        // Rounded-rectangle distance field and optical treatment authored for this app.
        private const val SOURCE =
            """
            uniform shader backdrop;
            uniform float2 size;
            uniform float radius;
            uniform float density;
            uniform float dark;
            uniform float opaque;
            uniform float press;
            uniform float2 light;
            uniform float bend;
            uniform float droplet;

            half4 main(float2 p) {
                float2 c = p - size * 0.5;
                float2 q = abs(c) - size * 0.5 + radius;
                float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
                float depth = max(-sd, 0.0);
                float2 normal;
                if (q.x > 0.0 && q.y > 0.0) normal = normalize(q) * sign(c);
                else if (q.x > q.y) normal = float2(sign(c.x), 0.0);
                else normal = float2(0.0, sign(c.y));
                float edge = pow(clamp(1.0 - depth / (12.0 * density), 0.0, 1.0), 2.0);
                float optics = (1.0 - opaque) * bend;
                float2 lens = -normal * edge * density * (8.0 + press * 3.0) * optics;
                lens -= c * mix(0.018, 0.04762, droplet) * (1.0 - edge) * optics;
                float2 uv = clamp(p + lens, float2(1.0), size - 1.0);
                float2 prism = normal * edge * density * mix(0.65, 1.05, droplet) * optics;
                half4 base = backdrop.eval(uv);
                base.r = backdrop.eval(clamp(uv + prism, float2(1.0), size - 1.0)).r;
                base.b = backdrop.eval(clamp(uv - prism, float2(1.0), size - 1.0)).b;
                half3 tint = mix(half3(0.99, 0.995, 1.0), half3(0.055, 0.065, 0.095), dark);
                float coat = mix(mix(0.23 + dark * 0.10, 0.08 + dark * 0.04, droplet), 0.94, opaque);
                half3 color = mix(base.rgb, tint, half(coat));
                color *= half(1.0 - droplet * 0.065);
                float specular = pow(max(dot(normal, normalize(light + 0.001)), 0.0), 5.0);
                float rim = exp(-depth / (1.4 * density));
                color += half3(0.77, 0.87, 1.0) * half(rim * (0.14 + specular * 0.35));
                color += half3(1.0, 0.97, 0.94) * half(edge * specular * (0.06 + press * 0.10));
                return half4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}
