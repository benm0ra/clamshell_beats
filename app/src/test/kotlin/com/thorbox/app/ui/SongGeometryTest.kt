// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class SongGeometryTest {
    @Test fun everyDotTargetsItsOwnPart() {
        val grid = SongGeometry(listOf(1, 3, 2), true)
        assertEquals(8, grid.cells)
        for ((i, part) in listOf(0, -1, 1, 1, 1, -1, 2, 2).withIndex()) {
            if (part >= 0) assertEquals(part, grid.pick((i + 0.5f) / grid.cells))
        }
        assertEquals(0, grid.pick(1.49f / grid.cells))
        assertEquals(1, grid.pick(1.51f / grid.cells))
        assertEquals(2, grid.pick(1f))
    }

    @Test fun classicTimelineHasNoGaps() {
        val grid = SongGeometry(listOf(1, 3), false)
        assertEquals(0, grid.pick(0.24f))
        assertEquals(1, grid.pick(0.26f))
        assertEquals(-1, SongGeometry(emptyList(), true).pick(0f))
    }
}
