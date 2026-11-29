package com.itimetable.lab.ui

import android.content.Context
import android.widget.ScrollView

/** Keep the platform touch gate consistent with the scroll range including floating chrome. */
internal class InsetScrollView(context: Context) : ScrollView(context) {
    override fun canScrollVertically(direction: Int): Boolean {
        if (childCount == 0) return false
        val range = (getChildAt(0).height + paddingTop + paddingBottom - height).coerceAtLeast(0)
        return if (direction < 0) scrollY > 0 else direction > 0 && scrollY < range
    }
}
