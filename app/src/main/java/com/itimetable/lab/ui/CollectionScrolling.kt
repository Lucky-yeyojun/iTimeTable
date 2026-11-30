package com.itimetable.lab.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.AbsListView
import android.widget.HorizontalScrollView
import android.widget.ListView

/** Keep recycled lists native and prevent snapshot refreshes from interrupting their inertia. */
internal class InsetListView(context: Context) : ListView(context) {
    init {
        tag = "page_list"
        if (!com.itimetable.lab.BuildConfig.CLASSIC_SCROLL) {
            setFriction(ViewConfiguration.getScrollFriction() * .8f)
            isScrollingCacheEnabled = false
        }
        isSmoothScrollbarEnabled = true
        setOnScrollListener(
            object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView?, state: Int) = keepGesture()

                override fun onScroll(view: AbsListView?, first: Int, visible: Int, total: Int) =
                    keepGesture()
            }
        )
    }

    private fun keepGesture() {
        (context as? MainActivity)?.deferUiRefresh(160)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) keepGesture()
        return super.dispatchTouchEvent(event)
    }
}

/** Horizontal selection strips retain native direction locking and accessibility. */
internal class InsetHorizontalScrollView(context: Context) : HorizontalScrollView(context) {
    init {
        overScrollMode =
            if (com.itimetable.lab.BuildConfig.CLASSIC_SCROLL) View.OVER_SCROLL_IF_CONTENT_SCROLLS
            else View.OVER_SCROLL_NEVER
        isSmoothScrollingEnabled = true
    }

    private fun keepGesture() {
        (context as? MainActivity)?.deferUiRefresh(160)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (l != oldl) keepGesture()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) keepGesture()
        return super.dispatchTouchEvent(event)
    }
}
