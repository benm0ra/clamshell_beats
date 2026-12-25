// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class PanelFitTest {
    @Test fun oneRowWhenItAllFits() = assertEquals(listOf(0..3), PanelFit.rows(listOf(50f, 50f, 50f, 50f), 212f, 4f))
    @Test fun twoEvenRowsRatherThanACrowdedOneAndALeftover() =
        assertEquals(listOf(0..2, 3..5), PanelFit.rows(List(6) { 50f }, 270f, 4f))
    @Test fun wideOnesGetTheirOwnRow() = assertEquals(listOf(0..0, 1..2), PanelFit.rows(listOf(500f, 50f, 50f), 200f, 4f))
    @Test fun aGroupStaysTogetherWhenItCan() {
        val mins = listOf(84f, 76f, 58f, 44f, 54f, 48f, 44f, 48f)          // LOOP: INFINITE | ONE SHOT, NOTE ON, LOOP | the loop's own
        val starts = listOf(false, true, false, false, true, false, false, false)
        assertEquals(listOf(0..3, 4..7), PanelFit.rows(mins, 278f, 4f, starts))
        assertEquals(2, PanelFit.rows(mins, 262f, 4f, starts).size)         // no room for that: still two rows, not three
    }
    @Test fun nothingIsNoRows() = assertEquals(emptyList(), PanelFit.rows(emptyList(), 200f, 4f))
    @Test fun everyControlIsPlacedOnceAndEveryRowFits() {
        val mins = listOf(65f, 58f, 44f, 80f, 48f, 62f, 56f, 48f)
        for (w in listOf(130f, 200f, 264f, 330f, 571f)) {
            val rows = PanelFit.rows(mins, w, 4f)
            assertEquals(mins.indices.toList(), rows.flatMap { it.toList() })
            for (r in rows) assert(r.sumOf { mins[it].toDouble() } + 4 * (r.count() - 1) <= w + 0.02)
        }
    }
}
