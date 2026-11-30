package com.itimetable.lab.domain

data class PageCollapse(val progress: Float, val largeAlpha: Float, val compactAlpha: Float)

object PageCollapseRules {
    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    fun at(offset: Int, distance: Int): PageCollapse {
        val progress = (offset.toFloat() / distance.coerceAtLeast(1)).coerceIn(0f, 1f)
        return PageCollapse(
            progress,
            1 - smooth((progress - .15f) / .7f),
            smooth((progress - .45f) / .5f),
        )
    }
}
