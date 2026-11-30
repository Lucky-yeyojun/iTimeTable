package com.itimetable.lab

import com.google.gson.Gson
import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class PageWallpaperRulesTest {
    @Test
    fun titlesHaveDistinctContinuousHandoffsAndRestoreFromPosition() {
        val top = PageCollapseRules.at(0, 100)
        assertEquals(1f, top.largeAlpha, 0f)
        assertEquals(0f, top.compactAlpha, 0f)
        val middle = PageCollapseRules.at(50, 100)
        assertTrue(middle.largeAlpha < 1f)
        assertTrue(middle.compactAlpha < .1f)
        val folded = PageCollapseRules.at(100, 100)
        assertEquals(0f, folded.largeAlpha, 0f)
        assertEquals(1f, folded.compactAlpha, 0f)
        val forward = (0..100).map { PageCollapseRules.at(it, 100) }
        assertTrue(
            forward.zipWithNext().all { (a, b) ->
                b.compactAlpha >= a.compactAlpha && b.largeAlpha <= a.largeAlpha
            }
        )
        assertEquals(forward[40], (100 downTo 0).map { PageCollapseRules.at(it, 100) }[60])
    }

    @Test
    fun titleProgressClampsAtBothEnds() {
        assertEquals(0f, PageCollapseRules.at(-80, 60).progress, 0f)
        assertEquals(1f, PageCollapseRules.at(999, 60).progress, 0f)
    }

    @Test
    fun imageCoversEitherViewportWithOneScale() {
        for ((w, h) in listOf(360f to 640f, 640f to 360f)) {
            val p = WallpaperFramingRules.place(1600, 900, w, h, WallpaperFraming())
            assertTrue(1600 * p.scale >= w)
            assertTrue(900 * p.scale >= h)
            assertTrue(p.left <= 0 && p.top <= 0)
            assertTrue(p.left + 1600 * p.scale >= w - .01f && p.top + 900 * p.scale >= h - .01f)
        }
    }

    @Test
    fun panAndZoomRemainInsideImageBounds() {
        val p = WallpaperFramingRules.place(1600, 900, 360f, 640f, WallpaperFraming(0f, 1f, 3f))
        assertTrue(p.left in (360 - 1600 * p.scale)..0f)
        assertTrue(p.top in (640 - 900 * p.scale)..0f)
        val bad =
            WallpaperFramingRules.place(
                1600,
                900,
                360f,
                640f,
                WallpaperFraming(Float.NaN, Float.POSITIVE_INFINITY, Float.NaN),
            )
        assertTrue(bad.scale.isFinite() && bad.left.isFinite() && bad.top.isFinite())
    }

    @Test
    fun olderStyleJsonKeepsCenteredUndistortedDefaults() {
        val style =
            Gson().fromJson("{\"background\":\"content://sample/image\"}", Style::class.java)
        assertEquals(.5f, style.wallpaperX, 0f)
        assertEquals(.5f, style.wallpaperY, 0f)
        assertEquals(1f, style.wallpaperZoom, 0f)
    }

    @Test
    fun backupRoundtripKeepsTheChosenFraming() {
        val p =
            ParsedSchedule(
                style =
                    Style(
                        background = "content://sample/image",
                        wallpaperX = .24f,
                        wallpaperY = .63f,
                        wallpaperZoom = 1.8f,
                    )
            )
        val restored = Transfer.readBackup(Transfer.backup(p))
        assertEquals(p.style.wallpaperX, restored.style.wallpaperX, 0f)
        assertEquals(p.style.wallpaperY, restored.style.wallpaperY, 0f)
        assertEquals(p.style.wallpaperZoom, restored.style.wallpaperZoom, 0f)
    }
}
