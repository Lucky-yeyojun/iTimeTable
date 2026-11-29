package com.itimetable.lab.ui

import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.OverScroller
import android.view.animation.DecelerateInterpolator
import com.google.android.material.bottomsheet.BottomSheetBehavior
import kotlin.math.*

/** Shared by columns, so a second finger cannot unlock the sheet under another wheel. */
internal class WheelSheetTouchGate(private val behavior: BottomSheetBehavior<*>) {
    private val owners = mutableSetOf<IosWheel>()
    private var wasDraggable = true

    fun acquire(wheel: IosWheel) {
        if (owners.isEmpty()) wasDraggable = behavior.isDraggable
        owners.add(wheel)
        behavior.isDraggable = false
    }

    fun release(wheel: IosWheel) {
        if (owners.remove(wheel) && owners.isEmpty()) behavior.isDraggable = wasDraggable
    }
}

internal open class IosWheel(
    context: Context,
    val label: String,
    minimum: Int,
    val maximum: Int,
    initial: Int,
    private val gestureGate: WheelSheetTouchGate? = null,
    val format: (Int) -> String,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scroller = OverScroller(context)
    private val row = context.dp(44).toFloat()
    private var index = initial.coerceIn(minimum, maximum).toFloat()
    var minimum = minimum
        set(next) {
            val bound = next.coerceAtMost(maximum)
            if (field == bound) return
            field = bound
            if (index < bound) setValue(bound)
            invalidate()
        }
    var onValueChanged: ((Int) -> Unit)? = null
    val value
        get() = index.roundToInt().coerceIn(minimum, maximum)
    val visualValue get() = index

    private var reported = value
    private var down = 0f
    private var origin = 0f
    private var velocity: VelocityTracker? = null
    private var snap: ValueAnimator? = null
    private enum class Motion { IDLE, TOUCH, FLING, SNAP }
    private var motion = Motion.IDLE
    private var pointer = MotionEvent.INVALID_POINTER_ID
    private var dragged = false
    private var lastY = 0f
    private var lastTickAt = 0L
    private val configuration = ViewConfiguration.get(context)

    init {
        contentDescription = label
        isFocusable = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setValue(value: Int) {
        stopMotion()
        index = value.coerceIn(minimum, maximum).toFloat()
        if (pointer != MotionEvent.INVALID_POINTER_ID) {
            motion = Motion.TOUCH
            origin = index
            down = lastY
        }
        report(false)
        invalidate()
    }

    private fun stopMotion() {
        motion = Motion.IDLE
        scroller.forceFinished(true)
        snap?.cancel()
        snap = null
    }

    private fun report(haptic: Boolean) {
        val next = value
        if (next != reported) {
            reported = next
            val now = SystemClock.uptimeMillis()
            if (haptic && now - lastTickAt >= 60) {
                lastTickAt = now
                selectionTick(frequent = true)
            }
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
        if (!isEnabled) return false
        if (event.actionMasked != MotionEvent.ACTION_DOWN) velocity?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopMotion()
                motion = Motion.TOUCH
                pointer = event.getPointerId(0)
                dragged = false
                down = event.y
                lastY = down
                origin = index
                velocity?.recycle()
                velocity = VelocityTracker.obtain().apply { addMovement(event) }
                gestureGate?.acquire(this)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val pointerIndex = event.findPointerIndex(pointer)
                if (pointerIndex < 0) return true
                lastY = event.getY(pointerIndex)
                if (dragged || abs(lastY - down) > configuration.scaledTouchSlop) {
                    dragged = true
                    index = (origin - (lastY - down) / row).coerceIn(minimum.toFloat(), maximum.toFloat())
                    report(true)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == pointer) {
                    val replacement = if (event.actionIndex == 0) 1 else 0
                    pointer = event.getPointerId(replacement)
                    down = event.getY(replacement)
                    lastY = down
                    origin = index
                    velocity?.clear()
                }
            }
            MotionEvent.ACTION_UP -> {
                velocity?.computeCurrentVelocity(1000, configuration.scaledMaximumFlingVelocity.toFloat())
                val speed = velocity?.getYVelocity(pointer) ?: 0f
                pointer = MotionEvent.INVALID_POINTER_ID
                if (!dragged) {
                    performClick()
                    snapToRow((index + (event.y - height / 2f) / row).roundToInt().coerceIn(minimum, maximum))
                } else if (abs(speed) >= configuration.scaledMinimumFlingVelocity) {
                    motion = Motion.FLING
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
                releaseTouch()
            }
            MotionEvent.ACTION_CANCEL -> {
                pointer = MotionEvent.INVALID_POINTER_ID
                snapToRow(haptic = false)
                releaseTouch()
            }
        }
        return true
    }

    private fun releaseTouch() {
        parent?.requestDisallowInterceptTouchEvent(false)
        gestureGate?.release(this)
        velocity?.recycle()
        velocity = null
    }

    private fun snapToRow(targetValue: Int = value, haptic: Boolean = true) {
        stopMotion()
        val target = targetValue.coerceIn(minimum, maximum).toFloat()
        if (abs(index - target) < .001f) {
            index = target
            report(false)
            invalidate()
            return
        }
        motion = Motion.SNAP
        snap =
            ValueAnimator.ofFloat(index, target).apply {
                duration = 160
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener {
                    index = it.animatedValue as Float
                    report(haptic)
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) { cancelled = true }
                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) {
                            index = target
                            motion = Motion.IDLE
                            report(false)
                            invalidate()
                        }
                    }
                })
                start()
            }
    }

    override fun computeScroll() {
        // A redraw while TOUCH or SNAP must never start a second position controller.
        if (motion != Motion.FLING) return
        if (scroller.computeScrollOffset()) {
            index = (scroller.currY / row).coerceIn(minimum.toFloat(), maximum.toFloat())
            report(true)
            invalidate()
            if (scroller.isFinished) snapToRow() else postInvalidateOnAnimation()
        } else snapToRow()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            val previous = value
            setValue(value + if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
            if (value != previous) selectionTick(frequent = true)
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
        val previous = value
        setValue(next)
        if (value != previous) selectionTick(frequent = true)
        return true
    }

    override fun onDetachedFromWindow() {
        stopMotion()
        pointer = MotionEvent.INVALID_POINTER_ID
        releaseTouch()
        super.onDetachedFromWindow()
    }
}
