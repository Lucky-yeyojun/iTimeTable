package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class AppearanceDefaultsTest {
    @Test fun defaultsMatchRecommendedTimetable() {
        val style = Style()
        assertEquals(63, style.itemHeight)
        assertEquals(6, style.radius)
        assertEquals(75, style.itemAlpha)
        assertEquals(50, style.otherWeekCourseAlpha)
        assertEquals(13, style.itemTextSize)
        assertTrue(style.itemCenterHorizontal && style.itemCenterVertical)
        assertFalse(style.showTime)
        assertEquals("#FFFFFF", style.background)
    }

    @Test fun recommendationPreservesBackgroundColorsAndVisibility() {
        val original = Style(itemHeight = 90, radius = 12, background = "content://test/wallpaper",
            courseTextColor = 0xff123456.toInt(), showTeacher = false, showGrid = true, showSun = false)
        val after = original.copy().apply { applyRecommendedCardAppearance() }
        assertEquals(original.background, after.background)
        assertEquals(original.courseTextColor, after.courseTextColor)
        assertFalse(after.showTeacher)
        assertTrue(after.showGrid)
        assertFalse(after.showSun)
        assertEquals(90, original.itemHeight)
        assertEquals(63, after.itemHeight)
    }

    @Test fun revertingCardParametersKeepsNewlyChosenBackground() {
        val previous = Style(itemHeight = 80, radius = 3, itemAlpha = 60, itemCenterVertical = false)
        val current = Style(background = "#F0E0FF", textColor = 0xff321654.toInt())
        current.applyCardAppearance(previous)
        assertEquals(80, current.itemHeight)
        assertEquals(60, current.itemAlpha)
        assertFalse(current.itemCenterVertical)
        assertEquals("#F0E0FF", current.background)
        assertEquals(0xff321654.toInt(), current.textColor)
    }
}
