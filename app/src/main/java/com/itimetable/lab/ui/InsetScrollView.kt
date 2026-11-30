package com.itimetable.lab.ui

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import com.itimetable.lab.BuildConfig
import com.itimetable.lab.domain.ScrollDynamics
import kotlin.math.abs
import kotlin.math.roundToInt

/** Native touch routing with frame independent inertia and an unscaled elastic content edge. */
internal open class InsetScrollView(context: Context) : ScrollView(context) {
    init {
        isSmoothScrollingEnabled = true
        isHorizontalFadingEdgeEnabled = false
        isVerticalFadingEdgeEnabled = false
        if (BuildConfig.CLASSIC_SCROLL) {
            // First 2.0.0 (821bd95): platform inertia and platform edge handling.
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
        } else {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            scrollBarSize = context.dp(2)
            scrollBarDefaultDelayBeforeFade = 500
            scrollBarFadeDuration = 180
            isScrollContainer = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            isNestedScrollingEnabled = false
        }
    }

    var onOffsetChanged: ((Int) -> Unit)? = null
    var contentClipTop: Int = 0

    override fun dispatchDraw(canvas: Canvas) {
        if (BuildConfig.CLASSIC_SCROLL || contentClipTop <= 0) {
            super.dispatchDraw(canvas)
            return
        }
        val saved = canvas.save()
        canvas.clipRect(scrollX, scrollY + contentClipTop, scrollX + width, scrollY + height)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saved)
    }

    private var velocity = 0f
    private var origin = 0f
    private var started = 0L
    private var rawEdge = 0f
    private var springFrom = 0f
    private var springStarted = 0L
    private var downX = 0f
    private var downY = 0f
    private var stopTap = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val reducedMotion
        get() =
            (context as? MainActivity)?.glassScene?.reducedMotion == true ||
                (android.os.Build.VERSION.SDK_INT >= 26 &&
                    !android.animation.ValueAnimator.areAnimatorsEnabled())

    private val range
        get() =
            if (childCount == 0) 0
            else (getChildAt(0).height + paddingTop + paddingBottom - height).coerceAtLeast(0)

    private fun edge(value: Float) {
        if (childCount > 0 && getChildAt(0).translationY != value) {
            getChildAt(0).translationY = value
            invalidate()
        }
    }

    private fun releaseEdge() {
        rawEdge = 0f
        springFrom = if (childCount > 0) getChildAt(0).translationY else 0f
        springStarted = SystemClock.uptimeMillis()
        if (reducedMotion) {
            springFrom = 0f
            edge(0f)
        } else if (springFrom != 0f) postInvalidateOnAnimation()
    }

    private fun keepGesture() {
        (context as? MainActivity)?.deferUiRefresh(160)
    }

    override fun fling(velocityY: Int) {
        keepGesture()
        if (BuildConfig.CLASSIC_SCROLL) {
            super.fling(velocityY)
            return
        }
        if (rawEdge != 0f) {
            releaseEdge()
            return
        }
        velocity = velocityY.toFloat().coerceIn(-18000f, 18000f)
        origin = scrollY.toFloat()
        started = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (BuildConfig.CLASSIC_SCROLL) {
            super.computeScroll()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (velocity != 0f || springFrom != 0f) keepGesture()
        if (velocity != 0f) {
            val t = (now - started) / 1000f
            val target = origin + ScrollDynamics.distance(velocity, t)
            scrollTo(0, target.roundToInt().coerceIn(0, range))
            if (target < 0 || target > range) {
                if (!reducedMotion) {
                    val speed = ScrollDynamics.velocity(velocity, t)
                    edge((-speed * .018f).coerceIn(-height * .1f, height * .1f))
                    releaseEdge()
                }
                velocity = 0f
            } else if (abs(ScrollDynamics.velocity(velocity, t)) < 12) velocity = 0f
            if (velocity != 0f) postInvalidateOnAnimation()
        } else super.computeScroll()
        if (springFrom != 0f) {
            val value = ScrollDynamics.spring(springFrom, (now - springStarted) / 1000f)
            if (abs(value) < .4f) {
                springFrom = 0f
                edge(0f)
            } else {
                edge(value)
                postInvalidateOnAnimation()
            }
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (BuildConfig.CLASSIC_SCROLL) return super.onInterceptTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            downX = event.x
            downY = event.y
        }
        if (
            event.actionMasked == MotionEvent.ACTION_MOVE &&
                abs(event.x - downX) > slop &&
                abs(event.x - downX) > abs(event.y - downY) * 1.35f
        )
            return false
        val native = super.onInterceptTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN && stopTap) return true
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !reducedMotion) {
            val dy = event.y - downY
            if (
                abs(dy) > slop &&
                    abs(dy) > abs(event.x - downX) * 1.35f &&
                    ((dy > 0 && !canScrollVertically(-1)) || (dy < 0 && !canScrollVertically(1)))
            )
                return true
        }
        return native
    }

    override fun overScrollBy(
        dx: Int,
        dy: Int,
        sx: Int,
        sy: Int,
        rx: Int,
        ry: Int,
        maxX: Int,
        maxY: Int,
        touch: Boolean,
    ): Boolean {
        if (BuildConfig.CLASSIC_SCROLL)
            return super.overScrollBy(dx, dy, sx, sy, rx, ry, maxX, maxY, touch)
        if (touch && !reducedMotion) {
            var remaining = dy
            if (rawEdge != 0f) {
                val previous = rawEdge
                rawEdge -= dy
                if (previous * rawEdge < 0) {
                    remaining = -rawEdge.roundToInt()
                    rawEdge = 0f
                } else remaining = 0
            }
            val proposed = sy + remaining
            if (proposed < 0 || proposed > range) {
                rawEdge += if (proposed < 0) -proposed.toFloat() else (range - proposed).toFloat()
                remaining = proposed.coerceIn(0, range) - sy
            }
            edge(ScrollDynamics.rubber(rawEdge, minOf(height.toFloat(), context.dp(320).toFloat())))
            return super.overScrollBy(dx, remaining, sx, sy, rx, ry, 0, 0, touch)
        }
        return super.overScrollBy(dx, dy, sx, sy, rx, ry, maxX, 0, touch)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (BuildConfig.CLASSIC_SCROLL) {
            if (event.actionMasked == MotionEvent.ACTION_MOVE) keepGesture()
            return super.dispatchTouchEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            stopTap = velocity != 0f || springFrom != 0f
            velocity = 0f
            springFrom = 0f
            rawEdge =
                ScrollDynamics.pullForOffset(
                    if (childCount > 0) getChildAt(0).translationY else 0f,
                    minOf(height.toFloat(), context.dp(320).toFloat()),
                )
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE) keepGesture()
        val handled = super.dispatchTouchEvent(event)
        if (
            event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
        )
            releaseEdge()
        return handled
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) keepGesture()
        onOffsetChanged?.invoke(t)
    }

    override fun canScrollVertically(direction: Int): Boolean {
        if (childCount == 0) return false
        return if (direction < 0) scrollY > 0 else direction > 0 && scrollY < range
    }

    override fun onDetachedFromWindow() {
        velocity = 0f
        springFrom = 0f
        rawEdge = 0f
        edge(0f)
        super.onDetachedFromWindow()
    }
}
