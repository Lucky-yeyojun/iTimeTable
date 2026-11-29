package com.itimetable.lab.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView

/** Keep native inertia intact when background data changes during a gesture. */
internal open class InsetScrollView(context: Context) : ScrollView(context) {
    init {
        isSmoothScrollingEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isVerticalScrollBarEnabled = false
        isHorizontalFadingEdgeEnabled = false
        isVerticalFadingEdgeEnabled = false
    }

    private fun keepGesture() {
        (context as? MainActivity)?.deferUiRefresh(160)
    }

    override fun fling(velocityY: Int) {
        keepGesture()
        super.fling(velocityY)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) keepGesture()
        return super.dispatchTouchEvent(event)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) keepGesture()
    }

    override fun canScrollVertically(direction: Int): Boolean {
        if (childCount == 0) return false
        val range = (getChildAt(0).height + paddingTop + paddingBottom - height).coerceAtLeast(0)
        return if (direction < 0) scrollY > 0 else direction > 0 && scrollY < range
    }
}
