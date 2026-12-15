// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.ui.phosphor

import com.thorbox.model.TrackKind
import kotlin.math.abs
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DotFieldTest {
    private fun near(want: Float, got: Float, tol: Float = 1e-3f) = assertTrue(abs(want - got) <= tol, "want $want ± $tol, got $got")

    @Test fun riseIsInstantFallDecays() {
        val f = DotField(4, 1, tauMs = 120f)
        f.lift(1, 0, 1f); f.step(8f)
        near(1f, f.shown[1])                                   // a rise lands within the frame
        f.clear(); f.step(120f)
        near(exp(-1f), f.shown[1])                             // one τ later: 1/e
        assertTrue(f.animating)
        repeat(60) { f.clear(); f.step(16f) }
        assertEquals(0f, f.shown[1]); assertFalse(f.animating) // settles to dark, then stops asking for frames
    }

    @Test fun sameTimeAtAnyFrameRate() {
        val a = DotField(1, 1, 200f); val b = DotField(1, 1, 200f)
        a.lift(0, 0, 1f); a.step(0f); b.lift(0, 0, 1f); b.step(0f)
        repeat(6) { a.clear(); a.step(1000f / 60f) }           // 100 ms at 60 Hz
        repeat(12) { b.clear(); b.step(1000f / 120f) }         // 100 ms at 120 Hz
        near(a.shown[0], b.shown[0], 1e-4f)
    }

    @Test fun splatSharesBetweenNeighbours() {
        val f = DotField(5, 1)
        f.splat(2.25f, 0f, 1f)
        near(0.75f, f.target[2]); near(0.25f, f.target[3]); assertEquals(0f, f.target[1])
        f.lift(-1, 0, 1f); f.lift(9, 9, 1f)                    // off the grid: ignored
    }

    @Test fun colourSlotFollowsTheBrightest() {
        val f = DotField(1, 1)
        f.lift(0, 0, 0.4f, colorSlot = 0); f.lift(0, 0, 0.9f, colorSlot = 1)
        assertEquals(1, f.slot[0].toInt()); near(0.9f, f.target[0])
    }
}

class DotFontTest {
    @Test fun widthsAndGlyphs() {
        assertEquals(17, DotFont.width("092"))                 // 3 × 5 columns + 2 gaps
        assertEquals(25, DotFont.width("017.3"))
        for (c in "0123456789.:-+ ") assertEquals(DotFont.H, DotFont.glyph(c).size)
        val f = DotField(DotFont.width("8"), DotFont.H)
        DotFont.write(f, "8", 0, 0)
        assertEquals(17, f.target.count { it > 0f })           // the 8 lights 17 dots
    }
}

class CharactersTest {
    @Test fun everySpriteIs20By16WithItsEyesOnIt() {
        for (c in Character.values()) {
            assertEquals(Character.H, c.mask.size, c.name)
            c.mask.forEach { assertEquals(Character.W, it.length, c.name) }
            c.eyes.forEach { assertTrue(it[0] in 0 until Character.W && it[1] in 0 until Character.H) }
        }
        for (a in Accessory.values()) a.cells.forEach { assertTrue(it[0] in 0 until 20 && it[1] in 0 until 16, a.name) }
        for (i in -1..7) Accessory.kitBadge(i).forEach { assertTrue(it[0] in 8..11 && it[1] in 1..2) }
    }

    @Test fun instrumentsMapToCharacters() {
        assertEquals(Character.RAT, Character.of(TrackKind.SAMPLER))
        assertEquals(Character.CAT, Character.of(TrackKind.SYNTH))
        assertEquals(Character.DOG, Character.of(TrackKind.DRUMS))
        assertEquals(Character.BLIP, Character.of(TrackKind.EMPTY))
    }

    @Test fun movesStaySmallAndFollowTheBeat() {
        val p = Pose()
        for (c in Character.values()) for (i in 0..400) {
            Moves.pose(p, c, i / 100.0, live = true, timeSec = i / 100f, seed = 0f)
            assertTrue(abs(p.dx) <= 1f && p.dy in 0f..1f && p.antenna in 0f..1f, "$c at ${i / 100.0}: ${p.dx}, ${p.dy}")
            assertTrue(p.dx % 1f == 0f && p.dy % 1f == 0f, "$c moves in whole dots")
        }
        Moves.pose(p, Character.RAT, 4.05, true, 0f, 0f); val down = p.dy
        Moves.pose(p, Character.RAT, 4.6, true, 0f, 0f)
        assertTrue(down > 0.3f && p.dy < down, "the rat nods down on the beat and comes back up")
        Moves.pose(p, Character.DOG, 0.02, true, 0f, 0f); val kick = p.dy
        Moves.pose(p, Character.DOG, 1.02, true, 0f, 0f)
        assertTrue(kick > p.dy, "Big Dawg drops harder on the kick (beat 1) than on the snare (beat 2)")
        assertTrue(p.stick != 0, "and flicks a stick on the snare")
        Moves.pose(p, Character.ROOSTER, 3.05, true, 0f, 0f); val bob = p.dy
        Moves.pose(p, Character.ROOSTER, 3.6, true, 0f, 0f)
        assertTrue(bob > 0f && p.dx == 1f, "Pollo bobs on the beat and pecks forward on the off-beat")
        Moves.pose(p, Character.GOAT, 5.02, true, 0f, 0f)
        assertTrue(p.dy == 1f, "the goat head-bangs on the beat")
        Moves.pose(p, Character.CAPYBARA, 1.03, true, 0f, 0f)
        assertTrue(p.dy == 1f && p.dx == 0f, "Velvet Capy nods on 2 (the backbeat)")
        Moves.pose(p, Character.CAPYBARA, 2.03, true, 0f, 0f)
        assertTrue(p.dy == 0f, "but not on 3")
        Moves.pose(p, Character.CAPYBARA, 2.72, true, 0f, 0f)
        assertTrue(p.dx == 1f, "and leans into the swung off-beat")
        Moves.pose(p, Character.CAT, 2.5, live = false, timeSec = 1f, seed = 0f)
        assertEquals(0f, p.dx); assertEquals(0f, p.dy)         // idle: no motion, only breathing
    }

    @Test fun paintStaysOnTheGridAndShowsState() {
        val f = DotField(Character.W, Character.H)
        val p = Pose()
        Moves.pose(p, Character.CAT, 0.5, true, 0f, 0f)
        Moves.paint(f, Character.CAT, Accessory.BASS, null, p, Eyes.ACCENT, 1f)
        assertTrue(f.target.count { it > 0f } > 60)
        assertTrue(f.slot.any { it.toInt() == 1 }, "soloed: accent eyes")
        f.clear(); p.reset()
        Moves.paint(f, Character.RAT, Accessory.NONE, null, p, Eyes.CLOSED, 0.3f)
        assertTrue(f.target.all { it <= 0.31f }, "muted: dim, eyes shut")
        assertEquals(0f, f.target[6 * Character.W + 6])
    }
}
