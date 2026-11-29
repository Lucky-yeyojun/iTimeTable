package com.itimetable.lab

import com.itimetable.lab.domain.*
import org.junit.Assert.*
import org.junit.Test

class GridSelectionTest {
    private val anchor = GridSelection(3, 7, 7)
    private val busy =
        listOf(
            Meeting(day = 3, startNode = 3, step = 2),
            Meeting(day = 3, startNode = 11, step = 2),
            Meeting(day = 4, startNode = 8, step = 3),
        )

    @Test
    fun spanSnapsWithinNearestSameDayCollisions() {
        assertEquals(GridSelection(3, 7, 10), GridSelectionRules.resize(anchor, 8, 20, busy))
        assertEquals(GridSelection(3, 5, 7), GridSelectionRules.resize(anchor, -10, 20, busy))
        assertEquals(GridSelection(3, 7, 9), GridSelectionRules.resize(anchor, 2, 20, busy))
    }

    @Test
    fun endPointsClampAndReversingReturnsToAnchor() {
        assertEquals(
            GridSelection(3, 1, 7),
            GridSelectionRules.resize(anchor, -50, 20, emptyList()),
        )
        assertEquals(
            GridSelection(3, 7, 20),
            GridSelectionRules.resize(anchor, 50, 20, emptyList()),
        )
        assertEquals(anchor, GridSelectionRules.resize(anchor, 0, 20, busy))
    }

    @Test
    fun occupiedIncludesAllSpannedPeriodsButNotAdjacentOnes() {
        assertTrue(GridSelectionRules.occupied(3, 4, busy))
        assertFalse(GridSelectionRules.occupied(3, 5, busy))
        assertFalse(GridSelectionRules.occupied(2, 4, busy))
    }
}
