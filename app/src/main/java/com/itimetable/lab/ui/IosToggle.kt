package com.itimetable.lab.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.OvershootInterpolator
import android.widget.Checkable
import androidx.core.graphics.ColorUtils
import kotlin.math.abs

internal const val IOS_ACCENT = 0xffff2d65.toInt()

/** A checkable native View: tap or horizontal drag, with a translucent pressed thumb. */
internal class IosToggle(context: Context) : View(context), Checkable {
    private var checked = false
    private var position = 0f
    private var held = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var startPosition = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = RectF()
    private var slide: ValueAnimator? = null
    private var press: ValueAnimator? = null
    var onCheckedChange: ((Boolean) -> Unit)? = null
    private val reduced
        get() =
            (context as? MainActivity)?.glassScene?.reducedMotion == true ||
                (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun isChecked() = checked

    override fun setChecked(value: Boolean) {
        checked = value
        position = if (value) 1f else 0f
        invalidate()
    }

    override fun toggle() {
        commit(!checked)
    }

    private fun commit(value: Boolean) {
        val changed = checked != value
        checked = value
        slide?.cancel()
        val target = if (value) 1f else 0f
        if (reduced) {
            position = target
            invalidate()
        } else
            slide =
                ValueAnimator.ofFloat(position, target).apply {
                    duration = 280
                    interpolator = OvershootInterpolator(.85f)
                    addUpdateListener {
                        position = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
        if (changed) {
            actionTick()
            (context as? MainActivity)?.deferUiRefresh(340)
            onCheckedChange?.invoke(value)
            sendAccessibilityEvent(
                android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            )
        }
    }

    private fun animateHeld(target: Float) {
        press?.cancel()
        if (reduced) {
            held = 0f
            invalidate()
            return
        }
        press =
            ValueAnimator.ofFloat(held, target).apply {
                duration = if (target == 1f) 130 else 320
                if (target == 0f) interpolator = OvershootInterpolator(1.2f)
                addUpdateListener {
                    held = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = 51f * d
        val h = 31f * d
        track.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        paint.shader = null
        paint.color =
            ColorUtils.blendARGB(
                if (context.darkTheme()) 0xff54555c.toInt() else 0xffc7c8cd.toInt(),
                IOS_ACCENT,
                position.coerceIn(0f, 1f),
            )
        canvas.drawRoundRect(track, h / 2, h / 2, paint)
        val resting = 13.5f * d
        val radius = resting * (1f + held * .12f)
        val x = track.left + 15.5f * d + (w - 31f * d) * position
        val y = track.centerY()
        paint.shader =
            RadialGradient(
                x,
                y + 2 * d,
                radius * 1.32f,
                intArrayOf(0x35000000, 0),
                floatArrayOf(.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(x, y + 2 * d, radius * 1.32f, paint)
        val alpha = (255 - held.coerceIn(0f, 1f) * 65).toInt()
        paint.shader =
            LinearGradient(
                x,
                y - radius,
                x,
                y + radius,
                intArrayOf(Color.argb(alpha, 255, 255, 255), Color.argb(alpha, 242, 244, 250)),
                null,
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d * .7f
        paint.color = 0xb3ffffff.toInt()
        canvas.drawCircle(x, y, radius - d * .4f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((90 + held * 50).toInt().coerceIn(0, 255), 255, 255, 255)
        canvas.drawOval(
            x - radius * .63f,
            y - radius * .74f,
            x + radius * .63f,
            y - radius * .30f,
            paint,
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val travel = context.dp(20).toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startPosition = position
                dragging = false
                slide?.cancel()
                animateHeld(1f)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy)) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    position = (startPosition + dx / travel).coerceIn(0f, 1f)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                animateHeld(0f)
                if (dragging) commit(position >= .5f) else performClick()
                dragging = false
                parent.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                animateHeld(0f)
                commit(checked)
                dragging = false
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        toggle()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = checked
    }

    override fun onDetachedFromWindow() {
        slide?.cancel()
        press?.cancel()
        super.onDetachedFromWindow()
    }
}
