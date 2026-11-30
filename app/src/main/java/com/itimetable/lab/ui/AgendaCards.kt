package com.itimetable.lab.ui

import android.content.Context
import android.graphics.*
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import kotlin.math.abs

internal class AgendaCheckView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val check = Path()
    var completed = false
        set(value) {
            field = value
            invalidate()
        }

    init {
        isFocusable = true
    }

    fun feedback(value: Boolean, animate: Boolean) {
        completed = value
        if (animate) {
            scaleX = .82f
            scaleY = .82f
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180)
                .setInterpolator(OvershootInterpolator(.8f))
                .start()
        }
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.CheckBox"

    override fun onInitializeAccessibilityNodeInfo(
        info: android.view.accessibility.AccessibilityNodeInfo
    ) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = completed
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = context.dp(9).toFloat()
        paint.color =
            if (completed) (if (context.darkTheme()) 0xff717784.toInt() else 0xffb4b9c2.toInt())
            else context.ink(0xffa1a5b0.toInt())
        paint.style = if (completed) Paint.Style.FILL else Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * 1.2f
        canvas.drawCircle(cx, cy, radius, paint)
        if (completed) {
            paint.color = Color.WHITE
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = resources.displayMetrics.density * 1.5f
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            check.reset()
            check.moveTo(cx - radius * .42f, cy)
            check.lineTo(cx - radius * .08f, cy + radius * .32f)
            check.lineTo(cx + radius * .44f, cy - radius * .32f)
            canvas.drawPath(check, paint)
        }
    }
}

/** Horizontal deletion yields to vertical scrolling as soon as direction is known. */
internal class SwipeAgendaCard(
    context: Context,
    private val surface: View,
    private val onDelete: () -> Unit,
) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var swiping = false
    private var deleting = false

    init {
        background =
            rounded(
                if (context.darkTheme()) 0xff2c2f36.toInt() else 0xffe8eaee.toInt(),
                context.dp(16).toFloat(),
            )
        clipToOutline = true
        addView(
            context.text("删除", 12f, Color.WHITE).apply { gravity = Gravity.CENTER },
            LayoutParams(context.dp(64), -1, Gravity.END),
        )
        addView(surface, LayoutParams(-1, -1))
        ViewCompat.replaceAccessibilityAction(
            this,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_DISMISS,
            "删除这一次日程",
        ) { _, _ ->
            remove()
            true
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                swiping = false
                surface.animate().cancel()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - startX
                val dy = event.y - startY
                if (!deleting && dx < -slop && abs(dx) > abs(dy) * 1.4f) {
                    swiping = true
                    (background as? android.graphics.drawable.GradientDrawable)?.setColor(
                        0xffda5363.toInt()
                    )
                    parent.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return swiping
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (deleting) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE ->
                surface.translationX = (event.x - startX).coerceIn(-width.toFloat(), 0f)
            MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                if (surface.translationX < -minOf(width * .24f, context.dp(72).toFloat())) remove()
                else
                    surface
                        .animate()
                        .translationX(0f)
                        .setDuration(220)
                        .withEndAction {
                            (background as? android.graphics.drawable.GradientDrawable)?.setColor(
                                if (context.darkTheme()) 0xff2c2f36.toInt() else 0xffe8eaee.toInt()
                            )
                        }
                        .setInterpolator(OvershootInterpolator(.5f))
                        .start()
                swiping = false
            }
            MotionEvent.ACTION_CANCEL -> {
                parent.requestDisallowInterceptTouchEvent(false)
                surface
                    .animate()
                    .translationX(0f)
                    .withEndAction {
                        (background as? android.graphics.drawable.GradientDrawable)?.setColor(
                            if (context.darkTheme()) 0xff2c2f36.toInt() else 0xffe8eaee.toInt()
                        )
                    }
                    .setDuration(160)
                    .start()
                swiping = false
            }
        }
        return true
    }

    private fun remove() {
        if (deleting) return
        deleting = true
        surface
            .animate()
            .translationX(-width.toFloat())
            .alpha(0f)
            .setDuration(160)
            .withEndAction { onDelete() }
            .start()
    }
}
