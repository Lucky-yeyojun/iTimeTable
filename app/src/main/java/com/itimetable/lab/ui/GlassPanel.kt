package com.itimetable.lab.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout

internal open class GlassPanel(context: Context, val scene: GlassScene, cornerDp: Int = 32) :
    FrameLayout(context) {
    val radius = context.dp(cornerDp).toFloat()
    var isDark = context.darkTheme()
        private set

    var press = 0f
        private set

    var lightX = -.65f
        private set

    var lightY = -.85f
        private set

    var refractionStrength = 1f
        set(value) {
            field = value
            invalidate()
        }

    var frosted: Boolean = false
        set(value) {
            field = value
            invalidate()
            invalidateOutline()
        }

    var adaptsToBackdrop = true
    var clipsContentToShape = true
    var pressFeedbackEnabled = true
    var onToneChanged: ((Boolean) -> Unit)? = null
    private var reportedTone: Boolean? = null
    private val rect = RectF()
    private val clip = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var touchAnimator: ValueAnimator? = null
    private var rimShader: Shader? = null
    private var rimDark = false
    private var rimX = Float.NaN

    init {
        scene.register(this)
        setWillNotDraw(false)
        clipChildren = false
        elevation = context.dp(8).toFloat()
        outlineProvider =
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                    outline.alpha = if (frosted) .14f else .45f
                }
            }
        if (Build.VERSION.SDK_INT >= 28) {
            outlineAmbientShadowColor = 0x28414d77
            outlineSpotShadowColor = 0x30414d77
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        rimShader = null
        invalidateOutline()
    }

    override fun onDraw(canvas: Canvas) {
        val luma = scene.luminance(this)
        val nextDark =
            if (!adaptsToBackdrop) context.darkTheme() else if (isDark) luma < .55f else luma < .36f
        isDark = nextDark
        if (reportedTone != isDark) {
            reportedTone = isDark
            onToneChanged?.invoke(isDark)
        }
        val save = canvas.save()
        canvas.clipPath(clip)
        if (!scene.drawBackdrop(this, canvas)) {
            val alpha = if (scene.reducedTransparency) 248 else if (frosted) 238 else 191
            paint.color =
                if (isDark) Color.argb(alpha, 26, 30, 43) else Color.argb(alpha, 246, 249, 255)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        drawSelection(canvas)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * .8f
        if (frosted) {
            paint.strokeWidth = resources.displayMetrics.density * .5f
            paint.color = if (isDark) 0x26ffffff else 0x99ffffff.toInt()
            val inset = paint.strokeWidth / 2
            canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, paint)
            paint.style = Paint.Style.FILL
            canvas.restoreToCount(save)
            return
        }
        if (rimShader == null || rimDark != isDark || rimX != lightX) {
            rimShader =
                LinearGradient(
                    width * (.25f + lightX * .2f),
                    0f,
                    width * (.75f - lightX * .2f),
                    height.toFloat(),
                    intArrayOf(
                        if (isDark) 0x88ffffff.toInt() else 0xddffffff.toInt(),
                        0x18ffffff,
                        0x66c8dfff,
                        0x66ffffff,
                    ),
                    floatArrayOf(0f, .45f, .72f, 1f),
                    Shader.TileMode.CLAMP,
                )
            rimDark = isDark
            rimX = lightX
        }
        paint.shader = rimShader
        val inset = paint.strokeWidth / 2
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
        canvas.restoreToCount(save)
    }

    protected open fun drawSelection(canvas: Canvas) {}

    override fun dispatchDraw(canvas: Canvas) {
        if (!clipsContentToShape) {
            super.dispatchDraw(canvas)
            return
        }
        val save = canvas.save()
        canvas.clipPath(clip)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!frosted && !scene.reducedMotion && width > 0 && height > 0) {
            lightX = (event.x / width * 2 - 1).coerceIn(-1f, 1f)
            lightY = (event.y / height * 2 - 1).coerceIn(-1f, 1f) - .5f
            if (pressFeedbackEnabled)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> animatePress(1f)
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> animatePress(0f)
                }
            invalidate()
        }
        return super.dispatchTouchEvent(event)
    }

    private fun animatePress(target: Float) {
        touchAnimator?.cancel()
        touchAnimator =
            ValueAnimator.ofFloat(press, target).apply {
                duration = if (target == 1f) 130 else 420
                if (target == 0f) interpolator = OvershootInterpolator(1.35f)
                addUpdateListener {
                    press = (it.animatedValue as Float).coerceIn(-.08f, 1f)
                    scaleX = 1f + press * .018f
                    scaleY = 1f - press * .028f
                    invalidate()
                }
                start()
            }
    }

    override fun onDetachedFromWindow() {
        touchAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
