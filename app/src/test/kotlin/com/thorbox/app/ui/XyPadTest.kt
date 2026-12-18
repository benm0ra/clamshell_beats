// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class XyPadTest {
    private fun near(a: Float, b: Float, tol: Float = 1e-4f) = assertTrue(abs(a - b) <= tol, "$a vs $b")
    // 3 × 4 tiles over 900 × 800 px at density 2: gap 6, pad 18, head 60, foot 40
    private val g = FxTileGrid(3, 4, 900f, 800f, gap = 6f, pad = 18f, head = 60f, foot = 40f)

    @Test fun theFieldIsTheTileMinusItsPaddingAndText() {
        val f = g.field(4)                                       // row 1, col 1
        near(f.left, 300f + 6f + 18f); near(f.right, 600f - 6f - 18f)
        near(f.top, 200f + 6f + 60f); near(f.bottom, 400f - 6f - 40f)
    }

    @Test fun touchAndMarkerAgreeEverywhere() {
        val f = g.field(7)
        for (i in 0..10) {
            val x = i / 10f; val y = 1f - i / 10f
            near(f.valueX(f.pxX(x)), x); near(f.valueY(f.pxY(y)), y)
        }
        // y runs bottom → top
        near(f.valueY(f.bottom), 0f); near(f.valueY(f.top), 1f)
    }

    @Test fun edgesAreReachableAndClamped() {
        val f = g.field(0)
        assertEquals(0f, f.valueX(f.left)); assertEquals(1f, f.valueX(f.right))
        assertEquals(0f, f.valueX(0f), "the tile's margin still plays: clamps to 0")
        assertEquals(1f, f.valueX(10_000f), "sliding off the tile holds the edge, never wraps")
        assertEquals(1f, f.valueY(-50f)); assertEquals(0f, f.valueY(10_000f))
    }

    @Test fun cellsAndOutOfBounds() {
        assertEquals(0, g.cellAt(1f, 1f))
        assertEquals(11, g.cellAt(899f, 799f))
        assertEquals(11, g.cellAt(5000f, 5000f))
        assertEquals(0, g.cellAt(-5f, -5f))
        assertEquals(5, g.cellAt(650f, 300f))
    }

    @Test fun aDegenerateFieldStaysSane() {
        val f = XyField(10f, 10f, 10f, 10f)
        assertEquals(0.5f, f.valueX(3f)); assertEquals(0.5f, f.valueY(3f))
        val tiny = FxTileGrid(3, 4, 30f, 40f, 6f, 18f, 60f, 40f).field(0)
        assertTrue(tiny.width > 0f && tiny.height > 0f)
    }
}
