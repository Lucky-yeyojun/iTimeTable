package com.wakeup.lab.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.OverScroller
import kotlin.math.*

internal class IosWheel(
    context: Context,
    val label: String,
    var minimum: Int,
    val maximum: Int,
    initial: Int,
    val format: (Int) -> String,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scroller = OverScroller(context)
    private val row = context.dp(44).toFloat()
    private var index = initial.toFloat()
    var onValueChanged: ((Int) -> Unit)? = null
    val value
        get() = index.roundToInt().coerceIn(minimum, maximum)

    private var reported = value
    private var down = 0f
    private var origin = 0f
    private var velocity: VelocityTracker? = null
    private var snap: ValueAnimator? = null

    init {
        contentDescription = label
        isFocusable = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setValue(value: Int) {
        scroller.abortAnimation()
        snap?.cancel()
        index = value.coerceIn(minimum, maximum).toFloat()
        report(false)
        invalidate()
    }

    private fun report(haptic: Boolean) {
        val next = value
        if (next != reported) {
            reported = next
            if (haptic) selectionTick()
            onValueChanged?.invoke(next)
        }
        if (Build.VERSION.SDK_INT >= 30) stateDescription = format(next)
    }

    override fun onDraw(canvas: Canvas) {
        val center = height / 2f
        paint.color = if (context.darkTheme()) 0x224d5363 else 0x096e7588
        canvas.drawRoundRect(
            0f,
            center - row / 2,
            width.toFloat(),
            center + row / 2,
            context.dp(9).toFloat(),
            context.dp(9).toFloat(),
            paint,
        )
        val base = index.roundToInt()
        for (v in base - 3..base + 3) {
            if (v !in minimum..maximum) continue
            val offset = v - index
            val angle = offset * .42f
            val fade = (1 - abs(offset) / 3.2f).coerceIn(0f, 1f).pow(2)
            paint.color = context.ink(0xff202128.toInt())
            paint.alpha = (255 * fade).toInt()
            paint.textSize =
                resources.displayMetrics.scaledDensity * if (abs(offset) < .45f) 18f else 16f
            paint.typeface =
                Typeface.create(
                    "sans-serif",
                    if (abs(offset) < .45f) Typeface.BOLD else Typeface.NORMAL,
                )
            paint.textAlign = Paint.Align.CENTER
            val y = center + sin(angle) * row / .42f
            val save = canvas.save()
            canvas.scale(1 - abs(offset) * .045f, cos(angle).coerceAtLeast(.25f), width / 2f, y)
            canvas.drawText(
                format(v),
                width / 2f,
                y - (paint.ascent() + paint.descent()) / 2,
                paint,
            )
            canvas.restoreToCount(save)
        }
        paint.alpha = 255
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.abortAnimation()
                snap?.cancel()
                down = event.y
                origin = index
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                index =
                    (origin - (event.y - down) / row).coerceIn(minimum.toFloat(), maximum.toFloat())
                report(true)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(event)
                velocity?.computeCurrentVelocity(1000)
                val speed = velocity?.yVelocity ?: 0f
                if (abs(event.y - down) < context.dp(5)) {
                    index =
                        (index + (event.y - height / 2f) / row).coerceIn(
                            minimum.toFloat(),
                            maximum.toFloat(),
                        )
                    performClick()
                    snapToRow()
                } else if (abs(speed) > context.dp(160)) {
                    scroller.fling(
                        0,
                        (index * row).toInt(),
                        0,
                        -speed.toInt(),
                        0,
                        0,
                        (minimum * row).toInt(),
                        (maximum * row).toInt(),
                    )
                    postInvalidateOnAnimation()
                } else snapToRow()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                snapToRow()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        velocity?.addMovement(event)
        return true
    }

    private fun snapToRow() {
        val target = value.toFloat()
        snap =
            ValueAnimator.ofFloat(index, target).apply {
                duration = 180
                addUpdateListener {
                    index = it.animatedValue as Float
                    report(true)
                    invalidate()
                }
                start()
            }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            index = (scroller.currY / row).coerceIn(minimum.toFloat(), maximum.toFloat())
            report(true)
            invalidate()
            postInvalidateOnAnimation()
        } else if (abs(index - value) > .005f && snap?.isRunning != true) snapToRow()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            setValue(value + if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
            selectionTick()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.NumberPicker"
        info.rangeInfo =
            AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                minimum.toFloat(),
                maximum.toFloat(),
                value.toFloat(),
            )
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (Build.VERSION.SDK_INT >= 24)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
    }

    override fun performAccessibilityAction(action: Int, args: Bundle?): Boolean {
        val next =
            when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + 1
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - 1
                16908349 ->
                    args
                        ?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
                        ?.roundToInt() ?: value
                else -> return super.performAccessibilityAction(action, args)
            }
        setValue(next)
        selectionTick()
        return true
    }

    override fun onDetachedFromWindow() {
        snap?.cancel()
        scroller.abortAnimation()
        velocity?.recycle()
        velocity = null
        super.onDetachedFromWindow()
    }
}
