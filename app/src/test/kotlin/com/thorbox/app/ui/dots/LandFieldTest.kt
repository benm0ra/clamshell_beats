// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.dots

import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The landscape and the screen change, as numbers. */
class LandFieldTest {
    private val bands = FloatArray(48) { 0.2f + 0.6f * (it % 7) / 6f }
    /** Every row's height on screen this frame (one per row: the dot in the middle), far to near. */
    private fun rows(f: LandField, now: Float): List<Float> {
        val ys = ArrayList<Float>(); var n = 0
        f.draw(4000f, 300f, 1f, now) { x, y, _, heat, a, _ -> assertTrue(a in 0f..1f && heat in 0f..1f); if (x in 1990f..2075f && n++ >= 0) ys += y }
        return ys
    }

    @Test fun itRollsWithoutAStep() {
        val f = LandField(48); var t = 0f
        repeat(300) { t += 1f / 60f; f.step(t, true, bands, 0f) }
        var worst = 0f; var least = 99f; var last = rows(f, t)
        repeat(60) {
            t += 1f / 60f; f.step(t, true, bands, 0f)
            val now = rows(f, t)
            // a row moves a little each frame; when a new one is born, every row is one further along the list
            val same = now.indices.maxOf { i -> if (i in last.indices) abs(now[i] - last[i]) else 0f }
            val moved = (1 until minOf(now.size, last.size)).maxOf { i -> abs(now[i - 1] - last[i]) }
            worst = max(worst, minOf(same, moved)); least = minOf(least, same, moved); last = now
        }
        val spacing = 300f * 0.6f * 1.7f / LandField.ROWS
        assertTrue(worst < spacing * 0.6f, "the biggest move in a frame is $worst px, rows are $spacing apart")
        assertTrue(least > spacing * 0.15f, "and it moves in every frame: $least px in the stillest")
    }

    @Test fun aKickIsALineOfLightThatTravelsAway() {
        val f = LandField(48); var t = 0f; val quiet = FloatArray(48)
        fun step(beat: Float) { t += 1f / 60f; f.step(t, true, quiet, beat) }
        fun hottest(): Float { var y = 0f; var top = 0f; f.draw(800f, 300f, 1f, t) { _, yy, _, heat, _, _ -> if (heat > top) { top = heat; y = yy } }; return y }
        repeat(200) { step(0f) }
        step(1f); val near = hottest(); repeat(30) { step(0f) }; val far = hottest()
        assertTrue(far < near - 60f, "from $near to $far")
    }

    @Test fun itSettlesAndRestsWhenTheBeatStops() {
        val f = LandField(48); var t = 0f
        repeat(120) { t += 1f / 60f; f.step(t, true, bands, 0f) }
        assertTrue(f.energy > 0.9f)
        repeat(300) { t += 1f / 60f; f.step(t, false, bands, 0f) }
        assertEquals(0f, f.energy)
    }

    @Test fun theSweepOpensOneSideFirstAndAlwaysFinishes() {
        for (d in listOf(0f, 0.5f, 1f)) { assertEquals(1f, DotSweep.cover(d, 0f)); assertEquals(0f, DotSweep.cover(d, DotSweep.SEC + 1e-3f)) }
        assertTrue(DotSweep.cover(0f, 0.08f) < 0.2f && DotSweep.cover(1f, 0.08f) == 1f)
        assertEquals(0f, DotSweep.edge(0.5f, 0f)); assertEquals(0f, DotSweep.edge(0.5f, 1f))
    }
}
