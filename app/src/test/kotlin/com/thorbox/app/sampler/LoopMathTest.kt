// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.sampler

import com.thorbox.model.PlayMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoopMathTest {
    @Test fun handlesStayInTheSliceAndNeverCross() {
        val gap = 0.01f
        assertEquals(0f, LoopMath.dragStart(0.8f, -0.3f, gap))
        assertEquals(0.79f, LoopMath.dragStart(0.8f, 0.95f, gap), 1e-6f)
        assertEquals(1f, LoopMath.dragEnd(0.2f, 1.7f, gap))
        assertEquals(0.21f, LoopMath.dragEnd(0.2f, 0.1f, gap), 1e-6f)
        assertEquals(0f, LoopMath.dragStart(0.005f, 0.5f, gap))       // no room left: pinned, no exception
        assertEquals(1f, LoopMath.dragEnd(0.999f, 0f, gap))
    }

    @Test fun orderedRepairsBadPoints() {
        val (s, e) = LoopMath.ordered(0.9f, 0.2f, 0.01f)
        assertTrue(e - s >= 0.0099f && s in 0f..1f && e in 0f..1f)
        assertEquals(0f to 1f, LoopMath.ordered(Float.NaN, Float.NaN, 0.01f))
    }

    @Test fun minGapIsAFewMillisecondsWhateverTheSlice() {
        assertEquals(0.00128f, LoopMath.minGap(100_000), 1e-6f)
        assertEquals(0.5f, LoopMath.minGap(200))                       // a tiny slice: half of it
        assertTrue(LoopMath.minGap(0) > 0f)
    }

    @Test fun crossfadeIsAtMostHalfTheLoop() {
        assertEquals(0f, LoopMath.xfadeSpan(0.2f, 0.8f, 0f))
        assertEquals(0.3f, LoopMath.xfadeSpan(0.2f, 0.8f, 1f), 1e-6f)
        assertEquals(0.15f, LoopMath.xfadeSpan(0.2f, 0.8f, 0.5f), 1e-6f)
    }

    @Test fun snapsToTheNearestRisingZero() {
        val w = FloatArray(400) { sin(2 * PI * it / 100.0).toFloat() }  // rises through zero at 100, 200, 300
        assertTrue(abs(LoopMath.nearestZero(w, 190) - 200) <= 1)
        assertTrue(abs(LoopMath.nearestZero(w, 240) - 200) <= 1)        // 250 is nearer, but falling
    }

    @Test fun snappingLeavesSilenceAndOneSidedSoundAlone() {
        assertEquals(7, LoopMath.nearestZero(FloatArray(20), 7))
        assertEquals(5, LoopMath.nearestZero(FloatArray(20) { 0.5f }, 5))
        assertEquals(3, LoopMath.nearestZero(FloatArray(0), 3))
        val falling = FloatArray(20) { 1f - it / 10f - 0.05f }          // only falls through zero, near 9.5
        assertTrue(LoopMath.nearestZero(falling, 2) in 9..10)
    }

    @Test fun engineFramesBecomeFractionsOfTheSlice() {
        assertEquals(0.25f to 0.75f, LoopMath.toFractions(1250, 1750, 1000, 2000))
        assertNull(LoopMath.toFractions(900, 1750, 1000, 2000))         // outside the slice
        assertNull(LoopMath.toFractions(1250, 1260, 1000, 2000))        // too short
        assertNull(LoopMath.toFractions(0, 100, 0, 100))
    }

    @Test fun switchingToLoopByHandGetsASmallCrossfade() {
        val s = LoopMath.withMode(PadSlot(), PlayMode.LOOP)
        assertEquals(LoopMath.DEFAULT_XFADE, s.loopXfade)
        assertEquals(0.6f, LoopMath.withMode(PadSlot(loopXfade = 0.6f), PlayMode.LOOP).loopXfade)
        // an old project's hard-wrapped loop isn't touched by picking LOOP again
        assertEquals(0f, LoopMath.withMode(PadSlot(mode = PlayMode.LOOP), PlayMode.LOOP).loopXfade)
        assertEquals(0f, LoopMath.withMode(PadSlot(), PlayMode.GATE).loopXfade)
    }

    @Test fun infiniteSetsAFullLoop() {
        val s = LoopMath.infinite(PadSlot(pitch = 3), 0.2f to 0.9f, 0.98f)
        assertEquals(PlayMode.LOOP, s.mode); assertEquals(0.2f, s.loopStart); assertEquals(0.9f, s.loopEnd); assertEquals(3, s.pitch)
        assertTrue(LoopMath.infinite(PadSlot(), 0f to 1f, 0.5f).loopXfade > s.loopXfade)      // a rougher join fades longer
        val none = LoopMath.infinite(PadSlot(loopStart = 0.3f, loopEnd = 0.4f), null, -1f)
        assertEquals(0f, none.loopStart); assertEquals(1f, none.loopEnd); assertTrue(none.loopXfade > 0f)
    }

    @Test fun joinWordsFollowTheScore() {
        assertEquals(listOf("SEAMLESS", "SMOOTH", "GOOD", "ROUGH"), listOf(0.99f, 0.92f, 0.8f, 0.3f).map(LoopMath::joinWord))
        assertTrue(LoopMath.joinLine(0.92f).startsWith("92%"))
    }

    @Test fun thePadViewHoldsItsSliceWithAirAndStaysInTheSample() {
        val v = WaveMath.window(4000, 6000, 10_000)
        assertTrue(v.start < 0.4 && v.start + v.span > 0.6 && v.span < 0.25)
        val first = WaveMath.window(0, 1000, 10_000); assertEquals(0.0, first.start)
        val last = WaveMath.window(9000, 10_000, 10_000); assertTrue(last.start + last.span <= 1.0 + 1e-12)
        assertEquals(WaveMath.WHOLE, WaveMath.window(5, 5, 10)); assertEquals(WaveMath.WHOLE, WaveMath.window(0, 1, 0))
    }

    @Test fun flagsNeverOverlapAndTheSelectedOneAlwaysShows() {
        val xs = List<Float?>(16) { it * 10f }
        for (keep in 0 until 16) {
            val on = WaveMath.flags(xs, 24f, keep)
            assertTrue(on[keep])
            val shown = xs.indices.filter { on[it] }.map { xs[it]!! }
            assertTrue(shown.zipWithNext().all { (a, b) -> b - a >= 24f }, "keep $keep: $shown")
        }
        assertEquals(listOf(true, false, true), WaveMath.flags(listOf(0f, null, 50f), 24f, 1).toList())
    }
}
